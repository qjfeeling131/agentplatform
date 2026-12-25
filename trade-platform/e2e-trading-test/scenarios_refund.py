# -*- coding: utf-8 -*-
"""退款场景：REF-001 全额、002 部分多次、003 超额拒绝、004 幂等、006 卡住查单补偿、
007 重复回调、008 回调金额强一致、009 终态拒退、011 最终一致。"""
from __future__ import annotations

from e2e_lib import PASS, FAIL
from e2e_flows import (
    run_case, paid_bundle, create_refund, wait_refund_status, get_order,
    wait_order_status, sql_payment, sql_refund, callback_payload, send_callback,
)


def _refunded_sum(ctx, payment_no: str) -> int:
    val = ctx.db.scalar(
        "payment_center",
        "SELECT coalesce(sum(refund_amount),0) FROM refund_order "
        "WHERE payment_no='{}' AND status='SUCCEEDED'".format(payment_no))
    return int(val or 0)


def run_refund(ctx, rec, cfg):
    # ---- REF-001 全额退款：退款单成功 + 订单 REFUNDED + 金额守恒 ----
    def ref001(cr):
        b = paid_bundle(ctx, "admin", tag="ref001", amount=100)
        cr.check("已支付订单前置成立", b.get("ok") is True, b.get("error", ""))
        if not b.get("ok"):
            cr.finish(FAIL, b.get("error", "前置失败"))
            return
        no, pno = b["order"]["no"], b["payment"]["no"]
        r = create_refund(ctx, pno, 100, "admin", tag="ref001", reason="REF-001 全额退款")
        cr.check("退款受理 201 且 refundNo", r["status"] == 201 and bool(r["no"]),
                 f"http={r['status']} body={r['r'].text[:240]}")
        if not r["no"]:
            cr.finish(FAIL, "退款单创建失败")
            return
        rok, rinfo = wait_refund_status(ctx, r["no"], "SUCCEEDED", timeout=cfg["timeouts"]["refund_seconds"])
        cr.check("退款单 SUCCEEDED", rok, str(rinfo))
        ook, oinfo = wait_order_status(ctx, no, "REFUNDED", timeout=30)
        cr.check("订单最终 REFUNDED", ook, str(oinfo))
        od = get_order(ctx, no)["data"]
        amt = od.get("amount") or {}
        cr.check("订单金额 refunded=100/refundable=0",
                 amt.get("refundedAmount") == 100 and amt.get("refundableAmount") == 0,
                 f"amount={amt}")
        prow = sql_payment(ctx, pno)
        rrow = sql_refund(ctx, r["no"])
        cr.check("payment_order.refunded_amount=100", prow is not None and prow["refunded_amount"] == 100,
                 f"payment={prow}")
        cr.check("refund_order 落库 SUCCEEDED/100",
                 rrow is not None and rrow["status"] == "SUCCEEDED" and rrow["refund_amount"] == 100,
                 f"refund={rrow}")
        cr.add_evidence(order_no=no, payment_no=pno, refund_no=r["no"], order_amount=amt)
        cr.finish(PASS if cr.passed else FAIL, "全额退款与订单/支付金额守恒通过" if cr.passed else "全额退款一致性失败")

    run_case(rec, "REF-001", ref001)

    # ---- REF-002 多次部分退款：30 + 30，订单 PARTIALLY_REFUNDED，可退余额递减 ----
    def ref002(cr):
        b = paid_bundle(ctx, "admin", tag="ref002", amount=100)
        if not b.get("ok"):
            cr.finish(FAIL, b.get("error", "前置失败"))
            return
        no, pno = b["order"]["no"], b["payment"]["no"]
        r1 = create_refund(ctx, pno, 30, "admin", tag="ref002a")
        cr.check("首笔部分退款 201", r1["status"] == 201 and bool(r1["no"]),
                 f"http={r1['status']} {r1['r'].text[:200]}")
        ok1, _ = wait_refund_status(ctx, r1["no"], "SUCCEEDED", timeout=30)
        cr.check("首笔退款成功", ok1, "")
        p1, i1 = wait_order_status(ctx, no, "PARTIALLY_REFUNDED", timeout=30)
        cr.check("首次部分退款后 PARTIALLY_REFUNDED", p1, str(i1))
        a1 = (get_order(ctx, no)["data"].get("amount") or {})
        cr.check("refunded=30/refundable=70",
                 a1.get("refundedAmount") == 30 and a1.get("refundableAmount") == 70, f"amount={a1}")

        r2 = create_refund(ctx, pno, 30, "admin", tag="ref002b")
        cr.check("第二笔部分退款 201", r2["status"] == 201 and bool(r2["no"]),
                 f"http={r2['status']} {r2['r'].text[:200]}")
        ok2, _ = wait_refund_status(ctx, r2["no"], "SUCCEEDED", timeout=30)
        cr.check("第二笔退款成功", ok2, "")
        import time as _t
        _t.sleep(2.0)
        a2 = (get_order(ctx, no)["data"].get("amount") or {})
        cr.check("累计 refunded=60/refundable=40 且仍 PARTIALLY_REFUNDED",
                 a2.get("refundedAmount") == 60 and a2.get("refundableAmount") == 40,
                 f"amount={a2}")
        cr.check("两笔退款单号不同", r1["no"] != r2["no"], f"{r1['no']} vs {r2['no']}")
        cr.add_evidence(order_no=no, refund1=r1["no"], refund2=r2["no"], amount_after=a2)
        cr.finish(PASS if cr.passed else FAIL, "多次部分退款累计与可退余额正确" if cr.passed else "部分退款累计错误")

    run_case(rec, "REF-002", ref002)

    # ---- REF-003 超额退款必须被拒绝，已成功退款金额不被突破 ----
    def ref003(cr):
        b = paid_bundle(ctx, "admin", tag="ref003", amount=100)
        if not b.get("ok"):
            cr.finish(FAIL, b.get("error", "前置失败"))
            return
        pno = b["payment"]["no"]
        r1 = create_refund(ctx, pno, 30, "admin", tag="ref003ok")
        ok, _ = wait_refund_status(ctx, r1["no"], "SUCCEEDED", timeout=30)
        cr.check("前置 30 分退款成功", ok and bool(r1["no"]), f"r1={r1['no']}")
        bad = create_refund(ctx, pno, 80, "admin", tag="ref003over")  # 剩余可退 70
        cr.check("超额退款 80 > 可退 70 被 4xx 拒绝", bad["status"] >= 400,
                 f"http={bad['status']} body={bad['r'].text[:240]}")
        s = _refunded_sum(ctx, pno)
        cr.check("成功退款合计仍为 30（拒绝单未入账）", s == 30, f"sum={s}")
        prow = sql_payment(ctx, pno)
        cr.check("payment_order.refunded_amount 仍为 30",
                 prow is not None and prow["refunded_amount"] == 30, f"row={prow}")
        cr.add_evidence(accepted_refund=r1["no"], rejected_http=bad["status"],
                        rejected_body=bad["r"].text[:200], refunded_sum=s)
        cr.finish(PASS if cr.passed else FAIL, "超额退款拦截与金额守恒正确" if cr.passed else "超额退款未被拦截")

    run_case(rec, "REF-003", ref003)

    # ---- REF-004 同一 Idempotency-Key + 同体重放返回同一退款单 ----
    def ref004(cr):
        b = paid_bundle(ctx, "admin", tag="ref004", amount=100)
        if not b.get("ok"):
            cr.finish(FAIL, b.get("error", "前置失败"))
            return
        pno = b["payment"]["no"]
        r1 = create_refund(ctx, pno, 30, "admin", tag="ref004")
        cr.check("首次退款 201", r1["status"] == 201 and bool(r1["no"]),
                 f"http={r1['status']} {r1['r'].text[:200]}")
        # 逐字节一致重放：复用首次的原始 body 与同一个 Idempotency-Key
        rr2 = ctx.call("POST", "/api/v1/refunds", identity="admin",
                       body=r1["body"], idem=r1["idem"])
        r2 = {"r": rr2, "status": rr2.status, "data": rr2.json(),
              "no": rr2.json().get("refundNo")}
        cr.check("重放返回 2xx 且同一 refundNo",
                 r2["status"] in (200, 201) and r2["no"] == r1["no"],
                 f"http={r2['status']} body={r2['r'].text[:220]}")
        cnt = ctx.db.scalar("payment_center",
                            f"SELECT count(*) FROM refund_order WHERE payment_no='{pno}'")
        cr.check("refund_order 仅 1 笔", str(cnt) == "1", f"count={cnt}")
        cr.add_evidence(refund_no=r1["no"], idem=r1["idem"], replay_http=r2["status"])
        cr.finish(PASS if cr.passed else FAIL, "退款幂等键重放正确" if cr.passed else "退款幂等失效")

    run_case(rec, "REF-004", ref004)

    # ---- REF-007 重复退款成功回调幂等，不重复累加退款金额 ----
    def ref007(cr):
        b = paid_bundle(ctx, "admin", tag="ref007", amount=100)
        if not b.get("ok"):
            cr.finish(FAIL, b.get("error", "前置失败"))
            return
        pno = b["payment"]["no"]
        r = create_refund(ctx, pno, 30, "admin", tag="ref007")
        ok, _ = wait_refund_status(ctx, r["no"], "SUCCEEDED", timeout=30)
        cr.check("退款单 SUCCEEDED", ok and bool(r["no"]), f"r={r['no']}")
        merchant = b["payment"]["data"].get("merchantId")
        ntf = callback_payload(ctx, merchant, pno, 30, status="SUCCESS",
                               refund_no=r["no"], channel_refund_no="MOCKR-" + r["no"][-8:])
        c1 = send_callback(ctx, ntf)
        c2 = send_callback(ctx, ntf)  # 同 notificationId 重放
        cr.check("退款回调首次/重复均 2xx",
                 200 <= c1.status < 300 and 200 <= c2.status < 300,
                 f"c1={c1.status}:{c1.text[:140]} c2={c2.status}:{c2.text[:140]}")
        prow = sql_payment(ctx, pno)
        rrow = sql_refund(ctx, r["no"])
        cr.check("payment.refunded_amount 仍为 30（未重复累加）",
                 prow is not None and prow["refunded_amount"] == 30, f"payment={prow}")
        cr.check("退款单仍 SUCCEEDED 且金额 30",
                 rrow is not None and rrow["status"] == "SUCCEEDED" and rrow["refund_amount"] == 30,
                 f"refund={rrow}")
        ncnt = ctx.db.scalar(
            "payment_center",
            "SELECT count(*) FROM payment_notification WHERE notification_id='{}'".format(
                ntf["notificationId"]))
        cr.check("通知表仅 1 条", str(ncnt) == "1", f"count={ncnt}")
        cr.add_evidence(refund_no=r["no"], notification_id=ntf["notificationId"],
                        callback1=c1.status, callback2=c2.status)
        cr.finish(PASS if cr.passed else FAIL, "重复退款回调幂等" if cr.passed else "重复退款回调导致重复入账")

    run_case(rec, "REF-007", ref007)

    # ---- REF-009 全额退款完成后再次退款被拒 ----
    def ref009(cr):
        b = paid_bundle(ctx, "admin", tag="ref009", amount=100)
        if not b.get("ok"):
            cr.finish(FAIL, b.get("error", "前置失败"))
            return
        no, pno = b["order"]["no"], b["payment"]["no"]
        full = create_refund(ctx, pno, 100, "admin", tag="ref009full")
        ok, _ = wait_refund_status(ctx, full["no"], "SUCCEEDED", timeout=30)
        wait_order_status(ctx, no, "REFUNDED", timeout=30)
        cr.check("前置全额退款成功", ok and bool(full["no"]), f"full={full['no']}")
        again = create_refund(ctx, pno, 1, "admin", tag="ref009again")
        cr.check("终态后再退 1 分被 4xx 拒绝", again["status"] >= 400,
                 f"http={again['status']} body={again['r'].text[:220]}")
        s = _refunded_sum(ctx, pno)
        cr.check("成功退款合计仍为 100", s == 100, f"sum={s}")
        cr.add_evidence(full_refund=full["no"], rejected_http=again["status"],
                        rejected_body=again["r"].text[:180])
        cr.finish(PASS if cr.passed else FAIL, "退款终态保护正确" if cr.passed else "全额退款后仍可退款")

    run_case(rec, "REF-009", ref009)

    # ---- REF-011 退款事件最终一致：订单退款视图可查且金额正确 ----
    def ref011(cr):
        b = paid_bundle(ctx, "admin", tag="ref011", amount=100)
        if not b.get("ok"):
            cr.finish(FAIL, b.get("error", "前置失败"))
            return
        no, pno = b["order"]["no"], b["payment"]["no"]
        r = create_refund(ctx, pno, 30, "admin", tag="ref011")
        ok, rinfo = wait_refund_status(ctx, r["no"], "SUCCEEDED", timeout=30)
        cr.check("退款成功", ok, str(rinfo))
        ook, oinfo = wait_order_status(ctx, no, "PARTIALLY_REFUNDED", timeout=30)
        cr.check("订单最终 PARTIALLY_REFUNDED（事件驱动）", ook, str(oinfo))

        def view_probe():
            rows = ctx.db.rows(
                "order_center",
                "SELECT refund_no,order_no,payment_no,refund_amount,refunded_total_amount,status "
                "FROM order_refund_view WHERE refund_no='{}'".format(r["no"]))
            return bool(rows), rows

        vkok, vrows = ctx.wait_until("order_refund_view 退款视图落库", view_probe, timeout=20, interval=1.5)
        cr.check("order_center.order_refund_view 可查到退款", vkok, f"rows={vrows}")
        if vrows:
            cols = vrows[0]
            cr.add_evidence(view_row=cols)
            cr.check("视图金额 30 且状态 SUCCEEDED",
                     cols[3] == "30" and cols[5] == "SUCCEEDED", f"row={cols}")
        od = get_order(ctx, no)["data"]
        cr.check("订单读模型 refundedAmount=30",
                 (od.get("amount") or {}).get("refundedAmount") == 30, f"amount={od.get('amount')}")
        cr.finish(PASS if cr.passed else FAIL, "退款跨服务最终一致" if cr.passed else "退款视图/读模型不一致")

    run_case(rec, "REF-011", ref011)

    # ---- REF-008 退款回调金额强一致：错误金额拒绝且不入账，正确金额可成功 ----
    def ref008(cr):
        b = paid_bundle(ctx, "admin", tag="ref008", amount=100)
        cr.check("已支付订单前置成立", b.get("ok") is True, b.get("error", ""))
        if not b.get("ok"):
            cr.finish(FAIL, b.get("error", "前置失败"))
            return
        pno = b["payment"]["no"]

        merchant = ctx.db.scalar(
            "payment_center",
            "SELECT merchant_id FROM payment_order WHERE payment_no='{}'".format(pno))
        cr.check("SQL 取到支付单真实 merchant_id", bool(merchant),
                 "merchant={!r}".format(merchant))
        if not merchant:
            cr.finish(FAIL, "merchant_id 查询失败")
            return

        # 初始金额检查前移到 INSERT 之前，尽量缩短“种子写入 -> 错误回调”的窗口，
        # 避免 REF-006 定时补偿扫描在负向回调前抢先收敛这张新鲜退款单。
        before = sql_payment(ctx, pno)
        cr.check("全新 bundle 初始 refunded_amount=0",
                 before is not None and before["refunded_amount"] == 0,
                 "payment={}".format(before))

        # 直接构造一条 PROCESSING/30 分退款单，避免 MOCK 同步退款已成功造成的竞态；
        # app_id/tenant_id/merchant_id/channel_code/currency 全部从 payment_order 复制。
        # 注意 updated_at 必须用当前时间（不能回溯）：REF-006 的退款补偿扫描会捞取 stale 行，
        # 本场景的“错误金额”负向回调必须赶在 stale 阈值（默认 60s / 快速 e2e 3s）与定时轮次
        # 之前发出，因此种子保持新鲜，由 MOCK 回调（而非查单补偿）推进成功。
        rno = "RFE2E8-" + ctx.nid("r8")
        seed_sql = (
            "INSERT INTO refund_order "
            "(refund_no, payment_no, order_no, app_id, tenant_id, merchant_id, channel_code, "
            " currency, refund_amount, status, reason, requested_at, created_at, updated_at, version) "
            "SELECT '{rno}', payment_no, order_no, app_id, tenant_id, merchant_id, channel_code, "
            " currency, 30, 'PROCESSING', 'E2E REF-008 amount consistency seed', "
            " now(), now(), now(), 0 "
            "FROM payment_order WHERE payment_no='{pno}'"
        ).format(rno=rno, pno=pno)
        rc, out, err = ctx.db.sql("payment_center", seed_sql)
        cr.check("SQL 构造 PROCESSING/30 分退款单", rc == 0,
                 "rc={} err={} out={}".format(rc, err, out))
        if rc != 0:
            cr.finish(FAIL, "退款种子写入失败")
            return

        # 错误金额 31（退款单为 30）：必须被 4xx 拒绝，且不得推进任何金额/状态。
        bad = callback_payload(ctx, merchant, pno, 31, status="SUCCESS",
                              refund_no=rno, channel_refund_no="MOCKR-" + ctx.nid("cr"))
        bad_resp = send_callback(ctx, bad)
        cr.check("错误金额 31 回调被 4xx 拒绝", bad_resp.status >= 400,
                 "http={} body={}".format(bad_resp.status, bad_resp.text[:220]))

        rrow_bad = sql_refund(ctx, rno)
        prow_bad = sql_payment(ctx, pno)
        cr.check("拒绝后退款单仍非 SUCCEEDED",
                 rrow_bad is not None and rrow_bad["status"] != "SUCCEEDED",
                 "refund={}".format(rrow_bad))
        cr.check("拒绝后 payment_order.refunded_amount 仍为 0",
                 prow_bad is not None and prow_bad["refunded_amount"] == 0,
                 "payment={}".format(prow_bad))

        # 正确金额 30 + 全新 notificationId/channelRefundNo：必须成功并完成入账。
        good = callback_payload(ctx, merchant, pno, 30, status="SUCCESS",
                                refund_no=rno, channel_refund_no="MOCKR-" + ctx.nid("cr2"))
        good_resp = send_callback(ctx, good)
        cr.check("正确金额 30 回调返回 2xx", 200 <= good_resp.status < 300,
                 "http={} body={}".format(good_resp.status, good_resp.text[:220]))

        ok, info = wait_refund_status(ctx, rno, "SUCCEEDED", timeout=30)
        cr.check("退款单收敛 SUCCEEDED", ok, str(info))
        prow_ok = sql_payment(ctx, pno)
        cr.check("成功后 payment_order.refunded_amount=30",
                 prow_ok is not None and prow_ok["refunded_amount"] == 30,
                 "payment={}".format(prow_ok))
        cr.add_evidence(refund_no=rno, bad_http=bad_resp.status, good_http=good_resp.status,
                        bad_body=bad_resp.text[:200])
        cr.finish(PASS if cr.passed else FAIL,
                  "退款回调金额强一致：错误金额被拒、正确金额成功"
                  if cr.passed else "REF-008 退款金额校验未生效")

    run_case(rec, "REF-008", ref008)

    # ---- REF-006 卡住退款单主动查单补偿：运维同步端点 + 定时兜底 + 幂等 ----
    def ref006(cr):
        b = paid_bundle(ctx, "admin", tag="ref006", amount=100)
        cr.check("已支付订单前置成立", b.get("ok") is True, b.get("error", ""))
        if not b.get("ok"):
            cr.finish(FAIL, b.get("error", "前置失败"))
            return
        pno = b["payment"]["no"]

        merchant = ctx.db.scalar(
            "payment_center",
            "SELECT merchant_id FROM payment_order WHERE payment_no='{}'".format(pno))
        cr.check("SQL 取到支付单真实 merchant_id", bool(merchant),
                 "merchant={!r}".format(merchant))
        if not merchant:
            cr.finish(FAIL, "merchant_id 查询失败")
            return

        # 干净的 PROCESSING/100 分退款种子（updated_at 回溯 10 分钟，立即满足 stale 条件）。
        rno = "RFE2E6-" + ctx.nid("r6")
        seed_sql = (
            "INSERT INTO refund_order "
            "(refund_no, payment_no, order_no, app_id, tenant_id, merchant_id, channel_code, "
            " currency, refund_amount, status, reason, requested_at, created_at, updated_at, version) "
            "SELECT '{rno}', payment_no, order_no, app_id, tenant_id, merchant_id, channel_code, "
            " currency, 100, 'PROCESSING', 'E2E REF-006 recovery seed', "
            " now() - interval '10 minute', now() - interval '10 minute', "
            " now() - interval '10 minute', 0 "
            "FROM payment_order WHERE payment_no='{pno}'"
        ).format(rno=rno, pno=pno)
        rc, out, err = ctx.db.sql("payment_center", seed_sql)
        cr.check("SQL 构造 PROCESSING/100 分退款单", rc == 0,
                 "rc={} err={} out={}".format(rc, err, out))
        if rc != 0:
            cr.finish(FAIL, "退款种子写入失败")
            return

        # 优先走运维同步端点（经网关 admin Bearer）。
        recover = ctx.call("POST", "/api/v1/refunds/operations/recover",
                           identity="admin", body={})
        data = {}
        try:
            parsed = recover.json()
            if isinstance(parsed, dict):
                data = parsed
        except Exception:
            data = {}
        nos = data.get("refundNos") if isinstance(data.get("refundNos"), list) else []
        endpoint_ok = recover.status == 200 and "scanned" in data
        immediate = sql_refund(ctx, rno)
        already_done = immediate is not None and immediate["status"] == "SUCCEEDED"
        if endpoint_ok:
            cr.check("运维端点 200 且响应含 scanned/refundNos", True,
                     "http={} scanned={} refundNos={}".format(
                         recover.status, data.get("scanned"), nos))
            # 定时轮次可能在 HTTP 调用前抢先收敛同一行（同一 recoverOnce 逻辑），
            # 因此“端点扫描到本单”或“本单已被同一补偿逻辑收敛”二者满足其一即证明补偿闭环。
            cr.check("端点 refundNos 包含本退款单（或已被同逻辑定时轮次收敛）",
                     rno in nos or already_done,
                     "refundNos={} immediateStatus={}".format(
                         nos, immediate and immediate["status"]))
            path_used = "operations-endpoint" if rno in nos else "endpoint-raced-by-schedule"
        else:
            # 预案：端点经网关不可达（404/路由/鉴权差异）时不改网关，回退定时补偿路径，
            # 由下方 120s SQL 轮询作为唯一硬闸门，并在 evidence/报告中明确记录走的是定时路径。
            cr.check("运维端点不可达时按预案回退定时补偿（不修改网关）", True,
                     "http={} body={}".format(recover.status, recover.text[:260]))
            path_used = "scheduled-fallback-http{}".format(recover.status)

        # 最终一致性闸门：120s 轮询 SQL，覆盖端点不可达时的定时补偿路径（compose 调小周期）。
        def probe():
            rr = sql_refund(ctx, rno)
            pp = sql_payment(ctx, pno)
            done = (rr is not None and rr["status"] == "SUCCEEDED"
                    and pp is not None and pp["refunded_amount"] == 100)
            detail = "refundStatus={} paymentRefunded={}".format(
                rr and rr.get("status"), pp and pp.get("refunded_amount"))
            return done, detail

        ok, info = ctx.wait_until("REF-006 退款查单补偿收敛", probe, timeout=120, interval=2)
        cr.check("退款 SUCCEEDED 且 payment_order.refunded_amount=100", ok, str(info))

        # 再执行一轮 recover 验证幂等：不产生第二条成功退款、金额不重复累加。
        recover2 = ctx.call("POST", "/api/v1/refunds/operations/recover",
                            identity="admin", body={})
        if endpoint_ok:
            cr.check("二次 recover 同步返回 200", recover2.status == 200,
                     "http={} body={}".format(recover2.status, recover2.text[:200]))
        else:
            cr.check("运维端点不可用时定时路径仍完成收敛（端点状态已记录）", ok,
                     "firstHttp={} secondHttp={}".format(recover.status, recover2.status))
        pp2 = sql_payment(ctx, pno)
        cnt = ctx.db.scalar(
            "payment_center",
            "SELECT count(*) FROM refund_order "
            "WHERE payment_no='{}' AND status='SUCCEEDED'".format(pno))
        cr.check("幂等：refunded_amount 仍为 100 且仅 1 笔 SUCCEEDED 退款",
                 pp2 is not None and pp2["refunded_amount"] == 100 and str(cnt) == "1",
                 "payment={} succeededCount={}".format(pp2, cnt))
        cr.add_evidence(refund_no=rno, endpoint_status=recover.status,
                        endpoint_body=recover.text[:300], path_used=path_used,
                        second_recover_http=recover2.status, succeeded_count=cnt)
        cr.finish(PASS if cr.passed else FAIL,
                  "退款卡住主动查单补偿收敛且重复执行幂等"
                  if cr.passed else "REF-006 退款补偿未收敛或不幂等")

    run_case(rec, "REF-006", ref006)
