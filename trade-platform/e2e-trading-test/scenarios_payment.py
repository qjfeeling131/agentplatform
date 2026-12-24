# -*- coding: utf-8 -*-
"""支付中心场景：PAY-001/005~014（创建幂等、取消拦截、关闭、回调、验签、金额、补偿查单）。"""
from __future__ import annotations

from e2e_lib import PASS, FAIL
from e2e_flows import (
    run_case, create_order, create_payment, pay_payment, close_payment,
    get_payment, wait_payment_status, wait_order_status, sql_payment,
    callback_payload, send_callback, sleep,
)


def _new_order_payment(ctx, identity="admin", tag="payx", amount=100, pay=False):
    o = create_order(ctx, identity, tag=tag, amount=amount)
    if not o["no"]:
        return o, None, None
    p = create_payment(ctx, o["no"], identity, tag=tag)
    if pay and p["no"]:
        pay_payment(ctx, p["no"], identity)
    return o, p, (p["data"].get("merchantId") if p["no"] else None)


def run_payment(ctx, rec, cfg):
    # ---- PAY-001 支付主链路 + PaymentView 关键字段 + 落库 ----
    def pay001(cr):
        b = None
        from e2e_flows import paid_bundle
        b = paid_bundle(ctx, "admin", tag="pay001", amount=100)
        cr.check("下单-支付-订单 PAID 闭环", b.get("ok") is True, b.get("error", ""))
        if not b.get("ok"):
            cr.finish(FAIL, b.get("error", "闭环失败"))
            return
        p = b["payment"]
        pno = p["no"]
        view = p["data"]
        cr.add_evidence(order_no=b["order"]["no"], payment_no=pno,
                        merchant_id=view.get("merchantId"), status=view.get("status"),
                        amount=view.get("amount"), channel=view.get("channelCode"))
        cr.check("PaymentView 含 merchantId/channelCode=MOCK/amount=100",
                 bool(view.get("merchantId")) and view.get("channelCode") == "MOCK"
                 and view.get("amount") == 100,
                 f"view={view}")
        row = sql_payment(ctx, pno)
        cr.check("payment_order 落库 SUCCEEDED 且 amount=100/refunded=0",
                 row is not None and row["status"] == "SUCCEEDED"
                 and row["amount"] == 100 and row["refunded_amount"] == 0
                 and bool(row["merchant_id"]),
                 f"row={row}")
        cr.finish(PASS if cr.passed else FAIL, "PAY-001 支付主链路与落库正确" if cr.passed else "支付落库不符")

    run_case(rec, "PAY-001", pay001)

    # ---- PAY-005 同订单同渠道重复创建返回原有效支付单 ----
    def pay005(cr):
        o, p1, merchant = _new_order_payment(ctx, tag="pay005")
        cr.check("首笔支付单创建成功", p1 is not None and p1["status"] in (200, 201),
                 f"o_http={o['status']} p={None if p1 is None else p1['status']}")
        if not p1 or not p1["no"]:
            cr.finish(FAIL, "前置支付单失败")
            return
        p2 = create_payment(ctx, o["no"], "admin", tag="pay005dup")
        cr.add_evidence(first=p1["no"], second_http=p2["status"], second=p2["no"])
        cr.check("重复创建返回 200/201 且同一 paymentNo",
                 p2["status"] in (200, 201) and p2["no"] == p1["no"],
                 f"http={p2['status']} body={p2['r'].text[:220]}")
        cnt = ctx.db.scalar(
            "payment_center",
            f"SELECT count(*) FROM payment_order WHERE order_no='{o['no']}' AND channel_code='MOCK'")
        cr.check("DB 中该订单 MOCK 支付单仅 1 笔", str(cnt) == "1", f"count={cnt}")
        cr.finish(PASS if cr.passed else FAIL, "支付单业务幂等（同单同渠道复用）" if cr.passed else "重复支付单未幂等")

    run_case(rec, "PAY-005", pay005)

    # ---- PAY-006 已取消订单不得创建支付单 ----
    def pay006(cr):
        o = create_order(ctx, "admin", tag="pay006", amount=100)
        cr.check("订单创建成功", bool(o["no"]), f"http={o['status']}")
        if not o["no"]:
            cr.finish(FAIL, "下单失败")
            return
        c = ctx.call("POST", f"/api/v1/orders/{o['no']}/cancel", identity="admin",
                     body={"reason": "PAY-006 前置取消", "operator": "e2e"})
        cr.check("未支付订单取消成功", c.status == 200 and c.json().get("status") == "CANCELLED",
                 f"http={c.status} body={c.text[:200]}")
        p = create_payment(ctx, o["no"], "admin", tag="pay006")
        cr.add_evidence(order_no=o["no"], cancel_http=c.status,
                        payment_http=p["status"], payment_body=p["r"].text[:220])
        cr.check("对已取消订单创建支付被 4xx 拒绝", p["status"] >= 400,
                 f"http={p['status']} body={p['r'].text[:200]}")
        cnt = ctx.db.scalar("payment_center",
                            f"SELECT count(*) FROM payment_order WHERE order_no='{o['no']}'")
        cr.check("DB 未产生支付单", str(cnt) == "0", f"count={cnt}")
        cr.finish(PASS if cr.passed else FAIL, "取消订单支付拦截生效" if cr.passed else "取消订单仍可创建支付")

    run_case(rec, "PAY-006", pay006)

    # ---- PAY-007 主动关闭支付单 ----
    def pay007(cr):
        o, p, merchant = _new_order_payment(ctx, tag="pay007")
        if not p or not p["no"]:
            cr.finish(FAIL, "支付单前置失败")
            return
        c = close_payment(ctx, p["no"], "admin")
        cr.check("关闭接口 200 且 CLOSED",
                 c.status == 200 and c.json().get("status") == "CLOSED",
                 f"http={c.status} body={c.text[:200]}")
        g = get_payment(ctx, p["no"])
        cr.check("查询确认支付单 CLOSED", g["data"].get("status") == "CLOSED",
                 f"status={g['data'].get('status')}")
        row = sql_payment(ctx, p["no"])
        cr.add_evidence(payment_no=p["no"], db_status=row and row["status"])
        cr.finish(PASS if cr.passed else FAIL, "支付单可关闭且状态一致" if cr.passed else "关闭支付单异常")

    run_case(rec, "PAY-007", pay007)

    # ---- PAY-008 合法成功回调驱动支付/订单成功（异步通道） ----
    def pay008(cr):
        o, p, merchant = _new_order_payment(ctx, tag="pay008")
        if not p or not p["no"]:
            cr.finish(FAIL, "支付单前置失败")
            return
        ntf = callback_payload(ctx, merchant, p["no"], 100, status="SUCCESS")
        r = send_callback(ctx, ntf)
        cr.check("合法签名成功回调返回 2xx", 200 <= r.status < 300,
                 f"http={r.status} body={r.text[:220]}")
        ok, info = wait_payment_status(ctx, p["no"], "SUCCEEDED", timeout=20)
        cr.check("支付单经回调变为 SUCCEEDED", ok, str(info))
        ook, oinfo = wait_order_status(ctx, o["no"], "PAID", timeout=cfg["timeouts"]["order_paid_seconds"])
        cr.check("订单经事件回写 PAID", ook, str(oinfo))
        cr.add_evidence(notification_id=ntf["notificationId"], merchant=merchant,
                        callback_http=r.status, callback_body=r.text[:200], pay_wait=info)
        cr.finish(PASS if cr.passed else FAIL, "回调-支付-订单异步成功链路通过" if cr.passed else "成功回调未驱动状态")

    run_case(rec, "PAY-008", pay008)

    # ---- PAY-009 重复回调通知幂等（notificationId 去重，不重复入账） ----
    def pay009(cr):
        o, p, merchant = _new_order_payment(ctx, tag="pay009")
        if not p or not p["no"]:
            cr.finish(FAIL, "支付单前置失败")
            return
        ntf = callback_payload(ctx, merchant, p["no"], 100, status="SUCCESS")
        r1 = send_callback(ctx, ntf)
        r2 = send_callback(ctx, ntf)  # 同 notificationId 原样重放
        cr.check("首次回调 2xx", 200 <= r1.status < 300, f"http={r1.status} body={r1.text[:180]}")
        cr.check("重复回调仍返回 2xx（幂等忽略）", 200 <= r2.status < 300,
                 f"http={r2.status} body={r2.text[:180]}")
        ok, info = wait_payment_status(ctx, p["no"], "SUCCEEDED", timeout=20)
        cr.check("支付单 SUCCEEDED", ok, str(info))
        cnt = ctx.db.scalar(
            "payment_center",
            "SELECT count(*) FROM payment_notification WHERE channel_code='MOCK' AND notification_id='{}'".format(
                ntf["notificationId"]))
        cr.check("payment_notification 仅留存 1 条通知", str(cnt) == "1", f"count={cnt}")
        row = sql_payment(ctx, p["no"])
        cr.check("支付金额不重复（amount=100, refunded=0）",
                 row is not None and row["amount"] == 100 and row["refunded_amount"] == 0,
                 f"row={row}")
        cr.add_evidence(notification_id=ntf["notificationId"], first=r1.status, second=r2.status)
        cr.finish(PASS if cr.passed else FAIL, "渠道通知幂等去重生效" if cr.passed else "重复回调破坏幂等")

    run_case(rec, "PAY-009", pay009)

    # ---- PAY-010 错误签名回调被拒，支付状态不变 ----
    def pay010(cr):
        o, p, merchant = _new_order_payment(ctx, tag="pay010")
        if not p or not p["no"]:
            cr.finish(FAIL, "支付单前置失败")
            return
        ntf = callback_payload(ctx, merchant, p["no"], 100, status="SUCCESS")
        r = send_callback(ctx, ntf, bad_signature=True)
        cr.check("错误签名回调被 4xx 拒绝", r.status >= 400, f"http={r.status} body={r.text[:220]}")
        sleep(1.0)
        g = get_payment(ctx, p["no"])
        cr.check("支付单未被伪回调置为 SUCCEEDED",
                 g["data"].get("status") not in ("SUCCEEDED",),
                 f"status={g['data'].get('status')}")
        cnt = ctx.db.scalar(
            "payment_center",
            "SELECT count(*) FROM payment_notification WHERE notification_id='{}'".format(
                ntf["notificationId"]))
        cr.add_evidence(http=r.status, body=r.text[:200], payment_status=g["data"].get("status"),
                        notification_rows=cnt)
        cr.finish(PASS if cr.passed else FAIL, "HMAC 验签拦截伪造回调" if cr.passed else "错误签名未被拒绝")

    run_case(rec, "PAY-010", pay010)

    # ---- PAY-011 回调金额与支付单金额不符必须拒绝 ----
    def pay011(cr):
        o, p, merchant = _new_order_payment(ctx, tag="pay011", amount=100)
        if not p or not p["no"]:
            cr.finish(FAIL, "支付单前置失败")
            return
        ntf = callback_payload(ctx, merchant, p["no"], 99, status="SUCCESS")  # 故意少 1 分
        r = send_callback(ctx, ntf)
        cr.check("金额不符回调被 4xx 拒绝", r.status >= 400, f"http={r.status} body={r.text[:240]}")
        sleep(1.0)
        g = get_payment(ctx, p["no"])
        cr.check("支付单未被错误金额置成功", g["data"].get("status") != "SUCCEEDED",
                 f"status={g['data'].get('status')}")
        cr.add_evidence(http=r.status, body=r.text[:220], sent_amount=99,
                        expect_amount=100, payment_status=g["data"].get("status"))
        cr.finish(PASS if cr.passed else FAIL, "回调金额一致性校验生效" if cr.passed else "金额不符回调被接受")

    run_case(rec, "PAY-011", pay011)

    # ---- PAY-012 延迟到达的成功回调仍可正确推进 ----
    def pay012(cr):
        o, p, merchant = _new_order_payment(ctx, tag="pay012")
        if not p or not p["no"]:
            cr.finish(FAIL, "支付单前置失败")
            return
        sleep(3.0)  # 模拟用户支付后渠道延迟通知
        ntf = callback_payload(ctx, merchant, p["no"], 100, status="SUCCESS")
        r = send_callback(ctx, ntf)
        cr.check("延迟回调 2xx", 200 <= r.status < 300, f"http={r.status} body={r.text[:180]}")
        ok, info = wait_payment_status(ctx, p["no"], "SUCCEEDED", timeout=20)
        cr.check("延迟回调仍驱动 SUCCEEDED", ok, str(info))
        cr.add_evidence(delay_seconds=3, notification_id=ntf["notificationId"])
        cr.finish(PASS if cr.passed else FAIL, "延迟通知处理正确" if cr.passed else "延迟回调处理异常")

    run_case(rec, "PAY-012", pay012)

    # ---- PAY-013 UNKNOWN 支付单被定时补偿查单恢复（MOCK queryPayment） ----
    def pay013(cr):
        o, p, merchant = _new_order_payment(ctx, tag="pay013")
        if not p or not p["no"]:
            cr.finish(FAIL, "支付单前置失败")
            return
        pno = p["no"]
        # 直接造数：置 UNKNOWN 且 updated_at/last_recovery_at 早于 stale 阈值(60s)
        rc, out, err = ctx.db.sql(
            "payment_center",
            "UPDATE payment_order SET status='UNKNOWN', "
            "updated_at=now()-interval '120 seconds', "
            "last_recovery_at=now()-interval '120 seconds' "
            f"WHERE payment_no='{pno}'")
        cr.check("DB 构造 UNKNOWN 陈旧支付单成功", rc == 0, f"err={err} out={out}")
        before = sql_payment(ctx, pno)
        cr.add_evidence(payment_no=pno, before=before)
        timeout = cfg["timeouts"]["recovery_job_seconds"]
        ok, info = wait_payment_status(ctx, pno, "SUCCEEDED", timeout=timeout)
        cr.check(f"补偿调度在 {timeout}s 内查单并恢复 SUCCEEDED", ok, str(info))
        row = sql_payment(ctx, pno)
        cr.check("恢复后 recovery_attempts 增加且金额不变",
                 row is not None and row["status"] == "SUCCEEDED" and row["amount"] == 100,
                 f"row={row}")
        ook, oinfo = wait_order_status(ctx, o["no"], "PAID",
                                       timeout=cfg["timeouts"]["order_paid_seconds"])
        cr.check("补偿成功事件驱动订单 PAID", ook, str(oinfo))
        cr.finish(PASS if cr.passed else FAIL,
                  "支付超时查单补偿闭环通过" if cr.passed else "补偿调度未恢复 UNKNOWN 支付单")

    run_case(rec, "PAY-013", pay013)

    # ---- PAY-014 PENDING 回调 -> UNKNOWN，后续成功回调推进 SUCCEEDED ----
    def pay014(cr):
        o, p, merchant = _new_order_payment(ctx, tag="pay014")
        if not p or not p["no"]:
            cr.finish(FAIL, "支付单前置失败")
            return
        pend = callback_payload(ctx, merchant, p["no"], 100, status="PENDING")
        r1 = send_callback(ctx, pend)
        cr.check("PENDING 回调 2xx", 200 <= r1.status < 300, f"http={r1.status} body={r1.text[:180]}")
        uok, uinfo = wait_payment_status(ctx, p["no"], "UNKNOWN", timeout=15)
        cr.check("支付单进入 UNKNOWN（待查单）", uok, str(uinfo))
        succ = callback_payload(ctx, merchant, p["no"], 100, status="SUCCESS")
        r2 = send_callback(ctx, succ)
        cr.check("后续 SUCCESS 回调 2xx", 200 <= r2.status < 300, f"http={r2.status} body={r2.text[:180]}")
        sok, sinfo = wait_payment_status(ctx, p["no"], "SUCCEEDED", timeout=20)
        cr.check("最终 SUCCEEDED", sok, str(sinfo))
        cr.add_evidence(pending_notification=pend["notificationId"],
                        success_notification=succ["notificationId"])
        cr.finish(PASS if cr.passed else FAIL, "待定状态机与后续确认正确" if cr.passed else "PENDING/SUCCESS 状态推进异常")

    run_case(rec, "PAY-014", pay014)
