# -*- coding: utf-8 -*-
"""取消与竞争场景：CAN-002 取消、CAN-003 幂等+Outbox 单事件、CAN-004 已支付拒消、CAN-005 竞争取消自动 RFC。"""
from __future__ import annotations

import threading
import time

from e2e_lib import PASS, FAIL
from e2e_flows import (
    run_case, create_order, create_payment, pay_payment, cancel_order,
    get_order, wait_order_status, wait_rfc_succeeded, get_compensation,
    wait_compensation_refunded, list_refunds,
)


def _outbox_cancelled_count(ctx, order_no: str) -> int:
    val = ctx.db.scalar(
        "order_center",
        "SELECT count(*) FROM order_outbox_event "
        "WHERE event_type='order.cancelled' AND payload LIKE '%{}%'".format(order_no))
    return int(val or 0)


def run_cancel(ctx, rec, cfg):
    # ---- CAN-002 未支付订单可取消，状态/历史正确 ----
    def can002(cr):
        o = create_order(ctx, "admin", tag="can002", amount=100)
        cr.check("下单成功", bool(o["no"]), f"http={o['status']}")
        if not o["no"]:
            cr.finish(FAIL, "下单失败")
            return
        r = cancel_order(ctx, o["no"], "admin", reason="CAN-002 用户主动取消")
        d = r.json()
        cr.check("取消接口 200 且 CANCELLED",
                 r.status == 200 and d.get("status") == "CANCELLED",
                 f"http={r.status} body={r.text[:220]}")
        g = get_order(ctx, o["no"])["data"]
        cr.check("查询确认 CANCELLED", g.get("status") == "CANCELLED", f"status={g.get('status')}")
        hist = ctx.db.scalar("order_center",
                             f"SELECT count(*) FROM order_status_history WHERE order_no='{o['no']}'")
        cr.add_evidence(order_no=o["no"], history_rows=hist, response=d)
        cr.check("order_status_history 记录状态流转", int(hist or 0) >= 1, f"rows={hist}")
        cr.finish(PASS if cr.passed else FAIL, "订单取消与状态留痕正确" if cr.passed else "取消流程异常")

    run_case(rec, "CAN-002", can002)

    # ---- CAN-003 重复取消幂等，且只产生一条 order.cancelled ----
    def can003(cr):
        o = create_order(ctx, "admin", tag="can003", amount=100)
        if not o["no"]:
            cr.finish(FAIL, "下单失败")
            return
        r1 = cancel_order(ctx, o["no"], "admin", reason="CAN-003 第一次")
        time.sleep(1.0)
        r2 = cancel_order(ctx, o["no"], "admin", reason="CAN-003 重复")
        cr.check("首次取消 200 CANCELLED",
                 r1.status == 200 and r1.json().get("status") == "CANCELLED",
                 f"http={r1.status} body={r1.text[:180]}")
        cr.check("重复取消幂等返回 2xx CANCELLED",
                 r2.status in (200, 201) and r2.json().get("status") == "CANCELLED",
                 f"http={r2.status} body={r2.text[:180]}")
        time.sleep(2.0)  # 等待 outbox 落库
        cnt = _outbox_cancelled_count(ctx, o["no"])
        cr.check("order_outbox_event 仅一条 order.cancelled", cnt == 1, f"count={cnt}")
        hist = ctx.db.scalar(
            "order_center",
            "SELECT count(*) FROM order_status_history WHERE order_no='{}' AND to_status='CANCELLED'".format(o["no"]))
        cr.add_evidence(order_no=o["no"], cancel_outbox=cnt, cancelled_history=hist,
                        first=r1.status, second=r2.status)
        cr.check("CANCELLED 状态历史仅一条（重复取消不重复流转）", int(hist or 0) == 1,
                 f"history={hist}")
        cr.finish(PASS if cr.passed else FAIL, "取消幂等且事件不重复" if cr.passed else "重复取消产生重复事件/流转")

    run_case(rec, "CAN-003", can003)

    # ---- CAN-004 已支付订单不允许直接取消 ----
    def can004(cr):
        from e2e_flows import paid_bundle
        b = paid_bundle(ctx, "admin", tag="can004", amount=100)
        cr.check("已支付前置成立", b.get("ok") is True, b.get("error", ""))
        if not b.get("ok"):
            cr.finish(FAIL, "已支付订单构造失败: " + str(b.get("error")))
            return
        no = b["order"]["no"]
        r = cancel_order(ctx, no, "admin", reason="CAN-004 试图取消已支付单")
        cr.check("已支付订单取消被 4xx 拒绝", r.status >= 400,
                 f"http={r.status} body={r.text[:240]}")
        g = get_order(ctx, no)["data"]
        cr.check("订单仍为 PAID", g.get("status") == "PAID", f"status={g.get('status')}")
        cnt = _outbox_cancelled_count(ctx, no)
        cr.check("未产生 order.cancelled 事件", cnt == 0, f"count={cnt}")
        cr.add_evidence(order_no=no, cancel_http=r.status, cancel_body=r.text[:220],
                        order_status=g.get("status"))
        cr.finish(PASS if cr.passed else FAIL, "已支付订单取消拦截正确" if cr.passed else "已支付订单被错误取消")

    run_case(rec, "CAN-004", can004)

    # ---- CAN-005 支付成功与用户取消竞争：取消胜出 -> 自动 RFC 退款 -> 补偿视图一致 ----
    def can005(cr):
        attempts = []
        formed = False
        last_detail = ""
        max_attempts = 10
        for i in range(1, max_attempts + 1):
            o = create_order(ctx, "admin", tag=f"race{i}", amount=100)
            if not o["no"]:
                attempts.append({"attempt": i, "stage": "create_order_failed", "http": o["status"]})
                continue
            p = create_payment(ctx, o["no"], "admin", tag=f"race{i}")
            if not p["no"]:
                attempts.append({"attempt": i, "stage": "create_payment_failed", "http": p["status"]})
                continue
            pno, no = p["no"], o["no"]

            # 真并发：pay 在独立线程执行，主线程按递增抖动立即发起 cancel，制造竞争窗口。
            pay_box: dict = {}

            def _do_pay():
                try:
                    pay_box["resp"] = pay_payment(ctx, pno, "admin")
                except Exception as e:  # noqa: BLE001
                    pay_box["err"] = repr(e)

            t = threading.Thread(target=_do_pay)
            t.start()
            time.sleep([0.0, 0.005, 0.01, 0.02, 0.03, 0.0, 0.015, 0.025, 0.04, 0.06][i - 1])
            cancel_r = cancel_order(ctx, no, "admin", reason=f"CAN-005 竞争取消尝试{i}")
            t.join(timeout=30)
            pay_r = pay_box.get("resp")

            attempt = {
                "attempt": i, "order_no": no, "payment_no": pno,
                "cancel_http": cancel_r.status,
                "cancel_status": (cancel_r.json() or {}).get("status"),
                "pay_http": getattr(pay_r, "status", None),
                "pay_status": (pay_r.json().get("paymentStatus") if pay_r is not None else None),
            }

            if cancel_r.status == 200 and (cancel_r.json() or {}).get("status") == "CANCELLED":
                # 取消胜出：验证最终一致性
                ok_c, info_c = wait_order_status(ctx, no, "CANCELLED", timeout=15)
                ok_r, info_r = wait_rfc_succeeded(ctx, pno, timeout=40)
                rfc_no = f"RFC-{pno}"
                ok_comp, info_comp = wait_compensation_refunded(ctx, no, rfc_no, timeout=25)
                refunds = list_refunds(ctx, pno)
                attempt.update(order_cancelled=ok_c, cancel_wait=str(info_c),
                               rfc_ok=ok_r, rfc_wait=str(info_r),
                               comp_ok=ok_comp, comp_wait=str(info_comp),
                               refunds=[(x.get("refundNo"), x.get("status"), x.get("refundAmount"))
                                        for x in refunds])
                attempts.append(attempt)
                cr.check(f"[尝试{i}] 订单最终 CANCELLED", ok_c, str(info_c))
                cr.check(f"[尝试{i}] 自动 RFC 退款 {rfc_no} SUCCEEDED", ok_r, str(info_r))
                cr.check(f"[尝试{i}] 补偿视图 REFUNDED 且 refundNo 一致", ok_comp, str(info_comp))
                if ok_c and ok_r and ok_comp:
                    formed = True
                    break
                last_detail = f"取消胜出但一致性未达成: {attempt}"
                break  # 已捕获取消分支，无需再制造竞争
            else:
                # 支付胜出，取消被状态机拒绝（合法裁决的另一种结局）
                time.sleep(1.5)
                g = get_order(ctx, no)["data"]
                attempt["final_order_status"] = g.get("status")
                attempts.append(attempt)
                last_detail = f"尝试{i} 支付胜出 cancel_http={cancel_r.status} order={g.get('status')}"

        cr.add_evidence(attempts=attempts, attempts_count=len(attempts))
        if formed:
            cr.check("至少一次竞争中取消胜出并完成 RFC 自动补偿", True, "")
            cr.finish(PASS, "竞争取消-自动 RFC 退款-补偿视图最终一致链路通过")
        else:
            # 若全部为支付胜出且取消被 4xx 拒绝，说明状态机正确但未在本轮观测到取消分支
            rejects_ok = all(
                a.get("cancel_http", 0) >= 400 and a.get("final_order_status") == "PAID"
                for a in attempts if "final_order_status" in a)
            cr.check("竞争分支被实际观测并验证", False,
                     f"未在 {max_attempts} 次尝试中构造取消胜出分支；{last_detail}")
            if rejects_ok and attempts:
                cr.finish(FAIL, "竞争取消的支付胜出裁决正确，但取消+RFC 分支本轮未被触发（测试时序窗口未命中，需检查并发构造）")
            else:
                cr.finish(FAIL, "竞争取消场景未达成，见 attempts 证据")

    run_case(rec, "CAN-005", can005)
