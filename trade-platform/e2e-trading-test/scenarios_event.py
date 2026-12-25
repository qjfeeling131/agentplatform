# -*- coding: utf-8 -*-
"""
事件总线 / 最终一致性 / 故障演练场景：
EVT-001 Outbox→MQ→Inbox 取证；EVT-002/003 MQ 中断与恢复；EVT-004 服务重启补发；
EVT-005 重复事件幂等；EVT-006 消费端宕机消息持久化；EVT-008/009/010 重试+DLQ+重放；
EVT-011 同聚合乱序旧版本拦截（OUT_OF_ORDER_VERSION）；EVT-012 内部事件租户伪造；CAN-007 取消事件重复等价。
"""
from __future__ import annotations

import json
import time

from e2e_lib import PASS, FAIL, BLOCKED, OUTBOX_DONE_STATUSES
from e2e_flows import (
    run_case, create_order, create_payment, pay_payment, paid_bundle,
    list_refunds, wait_rfc_succeeded,
)


def _as_list(resp) -> list:
    try:
        data = json.loads(resp.text)
        return data if isinstance(data, list) else (data.get("items") if isinstance(data, dict) else []) or []
    except Exception:
        return []


def _event_envelope(ctx, event_id, event_type, order_no, *, payment_no=None,
                    amount=100, tenant_override=None):
    app_id = ctx.claim("admin", "app_id") or ctx.cfg["identities"]["admin"]["app_id"]
    tenant_id = tenant_override if tenant_override is not None else ctx.claim("admin", "tenant_id")
    payload = {
        "eventId": event_id,
        "eventType": event_type,
        "occurredAt": __import__("e2e_lib").now_iso(),
        "orderNo": order_no,
        "appId": app_id,
        "tenantId": tenant_id,
        "reason": "e2e-trading-test " + event_type,
        "operator": "e2e-runner",
    }
    if payment_no:
        payload["paymentNo"] = payment_no
        payload["amount"] = amount
        payload["currency"] = "CNY"
    return payload


def _outbox_event(ctx, payment_no: str):
    rows = ctx.db.rows(
        "payment_center",
        "SELECT event_id,status,attempts FROM payment_outbox_event "
        "WHERE event_type='payment.succeeded' AND payload LIKE '%{}%' "
        "ORDER BY id DESC LIMIT 1".format(payment_no))
    return rows[0] if rows else None


def run_event(ctx, rec, cfg):
    chaos = cfg.get("chaos", {})
    mq_chaos = chaos.get("enable_mq_outage", True)
    restart_chaos = chaos.get("enable_service_restart", True)

    # ================= EVT-001 Outbox -> RabbitMQ -> Inbox 全链路取证 =================
    def evt001(cr):
        b = paid_bundle(ctx, "admin", tag="evt001", amount=100)
        cr.check("支付-订单 PAID 前置成立", b.get("ok") is True, b.get("error", ""))
        if not b.get("ok"):
            cr.finish(FAIL, b.get("error", "前置失败"))
            return
        pno, no = b["payment"]["no"], b["order"]["no"]
        ob = None
        ok, info = ctx.wait_until("payment_outbox 记录 payment.succeeded",
                                  lambda: ( (_outbox_event(ctx, pno) is not None), _outbox_event(ctx, pno)),
                                  timeout=15, interval=1.5)
        ob = info if ok else None
        cr.check("payment_outbox_event 存在 payment.succeeded", ok, str(info))
        if ob:
            eid, ob_status, attempts = ob[0], ob[1], ob[2]
            cr.add_evidence(event_id=eid, outbox_status=ob_status, attempts=attempts,
                            order_no=no, payment_no=pno)
            cr.check("Outbox 事件最终投递完成（DISPATCHED/PUBLISHED）",
                     ob_status in OUTBOX_DONE_STATUSES, f"status={ob_status}")

            def inbox_probe():
                rows = ctx.db.rows(
                    "order_center",
                    "SELECT consumer_name,status,retry_count FROM inbox_event WHERE event_id='{}'".format(eid))
                done = any(r[1] == "PROCESSED" for r in rows)
                return done, rows

            iok, irows = ctx.wait_until("order_center.inbox_event PROCESSED", inbox_probe,
                                        timeout=20, interval=1.5)
            cr.check("order-center inbox 幂等表记录 PROCESSED", iok, f"rows={irows}")
            cr.add_evidence(inbox_rows=irows)
        cr.finish(PASS if cr.passed else FAIL, "Outbox/MQ/Inbox 事件链路落库完整" if cr.passed else "事件链路取证失败")

    run_case(rec, "EVT-001", evt001)

    # ================= EVT-005 同一事件重复投递：PROCESSED 后 DUPLICATE =================
    def evt005(cr):
        o = create_order(ctx, "admin", tag="evt005", amount=100)
        p = create_payment(ctx, o["no"], "admin", tag="evt005")
        if not o["no"] or not p["no"]:
            cr.finish(FAIL, "前置订单/支付构造失败")
            return
        eid = "E2E-EVT005-" + ctx.nid("e")[-10:]
        payload = _event_envelope(ctx, eid, "order.cancelled", o["no"])
        outcomes = []
        for i in range(3):
            r = ctx.post_internal_event(eid, "order.cancelled", payload)
            oc = r.json().get("outcome")
            outcomes.append({"http": r.status, "outcome": oc, "body": r.text[:160]})
            time.sleep(0.5)
        cr.add_evidence(event_id=eid, outcomes=outcomes, order_no=o["no"], payment_no=p["no"])
        cr.check("首次投递 PROCESSED",
                 outcomes[0]["http"] == 200 and outcomes[0]["outcome"] == "PROCESSED",
                 str(outcomes[0]))
        cr.check("后两次同 eventId 投递均 DUPLICATE",
                 all(x["http"] == 200 and x["outcome"] == "DUPLICATE" for x in outcomes[1:]),
                 str(outcomes))
        # 错误签名必须拒绝
        bad = ctx.post_internal_event(eid, "order.cancelled", payload, bad_signature=True)
        cr.check("错误 HMAC 签名被 4xx 拒绝", bad.status >= 400, f"http={bad.status} body={bad.text[:160]}")
        cr.finish(PASS if cr.passed else FAIL, "事件 inbox 幂等与签名校验生效" if cr.passed else "重复事件语义异常")

    run_case(rec, "EVT-005", evt005)

    # ================= CAN-007 付费单重复取消事件：只产生一笔 RFC =================
    def can007(cr):
        b = paid_bundle(ctx, "admin", tag="can007", amount=100)
        if not b.get("ok"):
            cr.finish(FAIL, b.get("error", "前置失败"))
            return
        no, pno = b["order"]["no"], b["payment"]["no"]
        eid = "E2E-CAN007-" + ctx.nid("e")[-10:]
        payload = _event_envelope(ctx, eid, "order.cancelled", no)
        r1 = ctx.post_internal_event(eid, "order.cancelled", payload)
        time.sleep(0.5)
        r2 = ctx.post_internal_event(eid, "order.cancelled", payload)
        cr.add_evidence(event_id=eid, first=(r1.status, r1.json().get("outcome")),
                        second=(r2.status, r2.json().get("outcome")))
        cr.check("首次取消事件被处理", r1.status == 200 and r1.json().get("outcome") == "PROCESSED",
                 r1.text[:180])
        cr.check("重复取消事件 DUPLICATE", r2.status == 200 and r2.json().get("outcome") == "DUPLICATE",
                 r2.text[:180])
        rok, rinfo = wait_rfc_succeeded(ctx, pno, timeout=40)
        cr.check("RFC 自动退款成功", rok, str(rinfo))
        time.sleep(2.0)
        rfcs = [x for x in list_refunds(ctx, pno) if str(x.get("refundNo", "")).startswith("RFC-")]
        cr.check("RFC 退款恰好一笔（重复事件不重复退款）",
                 len(rfcs) == 1 and rfcs[0].get("refundNo") == f"RFC-{pno}",
                 f"rfcs={[(x.get('refundNo'), x.get('status')) for x in rfcs]}")
        cr.finish(PASS if cr.passed else FAIL, "重复取消事件收敛为单笔 RFC" if cr.passed else "重复取消导致多笔退款/异常")

    run_case(rec, "CAN-007", can007)

    # ================= EVT-012 伪造 tenantId 的内部事件不得改动原订单 =================
    def evt012(cr):
        o = create_order(ctx, "admin", tag="evt012", amount=100)
        p = create_payment(ctx, o["no"], "admin", tag="evt012")
        if not o["no"] or not p["no"]:
            cr.finish(FAIL, "前置构造失败")
            return
        no, pno = o["no"], p["no"]
        foreign_tenant = "00000000-0000-4000-8000-000000000001"
        eid = "E2E-EVT012-" + ctx.nid("e")[-10:]

        # 建支付单后，payment.created 事件会把订单合法地从 CREATED 推进到 PAYING（异步）。
        # 先轮询到订单状态连续两次读取不变（最多 12s），取得“稳定基线”，
        # 避免把正常生命周期迁移误判为伪造事件造成的越权改动。
        from e2e_flows import sql_payment
        stable_status, stable_hits, last_seen = None, 0, None
        deadline = time.time() + 12
        while time.time() < deadline:
            st = ctx.call("GET", f"/api/v1/orders/{no}", identity="admin").json().get("status")
            if st == last_seen:
                stable_hits += 1
                if stable_hits >= 2:
                    stable_status = st
                    break
            else:
                stable_hits = 0
                last_seen = st
            time.sleep(1.0)
        before_order = stable_status or last_seen
        row = sql_payment(ctx, pno)
        before_pay = row["status"] if row else None

        payload = _event_envelope(ctx, eid, "order.cancelled", no, tenant_override=foreign_tenant)
        r = ctx.post_internal_event(eid, "order.cancelled", payload)
        time.sleep(3.0)
        after_order = ctx.call("GET", f"/api/v1/orders/{no}", identity="admin").json().get("status")
        row2 = sql_payment(ctx, pno)
        after_pay = row2["status"] if row2 else None
        rfcs = [x for x in list_refunds(ctx, pno) if str(x.get("refundNo", "")).startswith("RFC-")]
        # 持久化铁证：订单状态历史中不得出现 CANCELLED（无论接口状态如何收敛）
        cancelled_hist = ctx.db.rows(
            "order_center",
            f"SELECT id,from_status,to_status,reason FROM order_status_history "
            f"WHERE order_no='{no}' AND to_status='CANCELLED'")
        cr.add_evidence(event_id=eid, order_no=no, payment_no=pno, forged_tenant=foreign_tenant,
                        http=r.status, outcome=r.json().get("outcome"),
                        settled_baseline_order=before_order, after_order=after_order,
                        before_pay=before_pay, after_pay=after_pay,
                        cancelled_history_rows=cancelled_hist, rfc_count=len(rfcs))
        cr.check("伪造租户事件被受理（作用域查询为空，ACK 不报错）", r.status == 200,
                 f"http={r.status} body={r.text[:180]}")
        cr.check("伪造取消事件未改变订单稳定状态且订单未被取消",
                 after_order == before_order and after_order != "CANCELLED",
                 f"{before_order} -> {after_order}")
        cr.check("order_status_history 无 CANCELLED 留痕", not cancelled_hist,
                 f"rows={cancelled_hist}")
        cr.check("原支付单未被关闭/退款", after_pay == before_pay and after_pay not in ("REFUNDED",),
                 f"{before_pay} -> {after_pay}")
        cr.check("未产生 RFC 退款", len(rfcs) == 0, f"rfcs={rfcs}")
        cr.finish(PASS if cr.passed else FAIL,
                  "内部事件按信封租户作用域隔离，伪造租户无法取消/退款他租户订单（CREATED→PAYING 为建支付单的合法迁移）"
                  if cr.passed else "存在内部事件租户越权改动")

    run_case(rec, "EVT-012", evt012)

    # ================= EVT-002 / EVT-003 MQ 中断滞留 + 恢复补发 =================
    cr2 = rec.case("EVT-002")
    cr3 = rec.case("EVT-003")
    rabbit = cfg["rabbit_container"]
    if not ctx.db.docker_available():
        cr2.finish(BLOCKED, "docker 不可用，无法做 MQ 中断演练")
        cr3.finish(BLOCKED, "docker 不可用，无法做 MQ 恢复演练")
    elif not mq_chaos:
        note = "本轮以 --no-chaos 显式跳过 MQ 停启演练（非能力缺失）；常规 MQ 链路见 EVT-001"
        cr2.finish(BLOCKED, note)
        cr3.finish(BLOCKED, note)
    else:
        stopped = False
        o = p = None
        try:
            ok, out = ctx.docker.stop(rabbit)
            stopped = ok
            cr2.check("docker stop rabbitmq 成功", ok, out[:200])
            if not ok:
                cr2.finish(FAIL, "停止 RabbitMQ 失败：" + out[:200])
                cr3.finish(BLOCKED, "RabbitMQ 未停止，恢复演练不适用")
            else:
                o = create_order(ctx, "admin", tag="evt002", amount=100)
                p = create_payment(ctx, o["no"], "admin", tag="evt002")
                pr = pay_payment(ctx, p["no"], "admin") if p["no"] else None
                cr2.check("MQ 中断期间支付同步链路仍成功（本地事务）",
                          pr is not None and pr.status == 200
                          and pr.json().get("paymentStatus") == "SUCCEEDED",
                          f"http={getattr(pr, 'status', None)} body={getattr(pr, 'text', '')[:180]}")
                time.sleep(3.0)
                ob = _outbox_event(ctx, p["no"]) if p["no"] else None
                cr2.check("payment.succeeded 滞留 Outbox 且未投递完成",
                          ob is not None and ob[1] not in OUTBOX_DONE_STATUSES, f"outbox={ob}")
                cr2.add_evidence(order_no=o["no"], payment_no=p["no"], outbox=ob)
                cr2.finish(PASS if cr2.passed else FAIL,
                           "MQ 故障时业务事务不丢事件（Outbox 滞留）" if cr2.passed else "MQ 中断期间事件留存异常")
        except Exception as e:  # noqa: BLE001
            cr2.check("MQ 中断演练无未捕获异常", False, repr(e))
            cr2.finish(FAIL, "EVT-002 异常: " + repr(e))
            # stopped=True 时恢复由 finally 负责并在那里给 cr3 结论；此处仅处理“停 MQ 前已异常”
            if not stopped and not cr3.status:
                cr3.finish(BLOCKED, "EVT-002 在停止 MQ 前异常，恢复演练未执行：" + repr(e)[:200])
        finally:
            if stopped:
                try:
                    ok_start, out_start = ctx.docker.start(rabbit)
                    tcp_ok = ctx.docker.wait_tcp("localhost", 5672, timeout=90)
                    cr3.check("RabbitMQ 重新启动且 5672 可达", ok_start and tcp_ok,
                              f"start={ok_start} tcp={tcp_ok} {out_start[:160]}")
                    if o and o.get("no"):
                        paid_ok, paid_info = ctx.wait_until(
                            "MQ 恢复后订单最终 PAID",
                            lambda: (ctx.call("GET", f"/api/v1/orders/{o['no']}", identity="admin")
                                     .json().get("status") == "PAID",
                                     ctx.call("GET", f"/api/v1/orders/{o['no']}", identity="admin")
                                     .json().get("status")),
                            timeout=cfg["timeouts"]["chaos_recover_seconds"], interval=2.0)
                        cr3.check("积压事件补发后订单 PAID", paid_ok, str(paid_info))
                        ob2 = _outbox_event(ctx, p["no"]) if p and p.get("no") else None
                        cr3.check("Outbox 事件最终投递完成（DISPATCHED）",
                                  ob2 is not None and ob2[1] in OUTBOX_DONE_STATUSES,
                                  f"outbox={ob2}")
                        cr3.add_evidence(order_no=o["no"] if o else None,
                                         payment_no=p["no"] if p else None, outbox=ob2)
                    cr3.finish(PASS if cr3.passed else FAIL,
                               "MQ 恢复后积压事件自动补发并最终一致" if cr3.passed else "MQ 恢复后未达成最终一致")
                except Exception as e:  # noqa: BLE001
                    cr3.check("MQ 恢复演练无未捕获异常", False, repr(e))
                    cr3.finish(FAIL, "EVT-003 异常: " + repr(e))

    # ================= EVT-004 payment-service 重启后事件继续投递 =================
    def evt004(cr):
        if not ctx.db.docker_available():
            cr.finish(BLOCKED, "docker 不可用")
            return
        if not restart_chaos:
            cr.finish(BLOCKED, "本轮 --no-chaos 跳过服务重启演练（非能力缺失）")
            return
        b = paid_bundle(ctx, "admin", tag="evt004", amount=100, wait_paid=False)
        if not b.get("ok") and not b.get("payment"):
            cr.finish(FAIL, b.get("error", "支付前置失败"))
            return
        no, pno = b["order"]["no"], b["payment"]["no"]
        ok, out = ctx.docker.restart(cfg["payment_container"])
        cr.check("docker restart payment-service 成功", ok, out[:200])
        tcp = ctx.docker.wait_tcp("localhost", 18082, timeout=90)
        cr.check("payment-service 18082 重新监听", tcp, "")
        # 给 Spring Boot 启动与 Outbox Relay 调度留出时间
        time.sleep(25.0)
        paid_ok, info = ctx.wait_until(
            "重启后订单 PAID",
            lambda: ((lambda g: (g["data"].get("status") == "PAID", g["data"].get("status")))(
                __import__("e2e_flows").get_order(ctx, no, "admin"))),
            timeout=cfg["timeouts"]["chaos_recover_seconds"], interval=2.0)
        cr.check("重启后 Outbox 继续投递，订单 PAID", paid_ok, str(info))
        from e2e_flows import sql_order
        row = sql_order(ctx, no)
        cr.check("订单 paid_amount=100 未重复累加", row is not None and row["paid_amount"] == 100,
                 f"row={row}")
        cr.add_evidence(order_no=no, payment_no=pno, order=row)
        cr.finish(PASS if cr.passed else FAIL, "服务重启后事件投递恢复且无重复入账" if cr.passed else "重启恢复失败")

    run_case(rec, "EVT-004", evt004)

    # ================= EVT-006 order-service 宕机期间消息持久化，恢复后消费 =================
    def evt006(cr):
        if not ctx.db.docker_available():
            cr.finish(BLOCKED, "docker 不可用")
            return
        if not restart_chaos:
            cr.finish(BLOCKED, "本轮 --no-chaos 跳过消费端宕机演练（非能力缺失）")
            return
        o = create_order(ctx, "admin", tag="evt006", amount=100)
        p = create_payment(ctx, o["no"], "admin", tag="evt006")
        if not o["no"] or not p["no"]:
            cr.finish(FAIL, "前置构造失败")
            return
        no, pno = o["no"], p["no"]
        stopped = False
        try:
            ok, out = ctx.docker.stop(cfg["order_container"])
            stopped = ok
            cr.check("docker stop order-service 成功", ok, out[:180])
            pr = pay_payment(ctx, pno, "admin")
            cr.check("消费端宕机期间支付仍成功", pr.status == 200
                     and pr.json().get("paymentStatus") == "SUCCEEDED",
                     f"http={pr.status} body={pr.text[:160]}")
            time.sleep(6.0)  # 消息在 RabbitMQ 持久化队列中堆积
        finally:
            if stopped:
                ctx.docker.start(cfg["order_container"])
                ctx.docker.wait_tcp("localhost", 18081, timeout=90)
                time.sleep(25.0)  # 等待 Spring Boot 启动与监听容器就绪
        paid_ok, info = ctx.wait_until(
            "order-service 恢复后消费堆积消息并 PAID",
            lambda: ((lambda g: (g["data"].get("status") == "PAID", g["data"].get("status")))(
                __import__("e2e_flows").get_order(ctx, no, "admin"))),
            timeout=cfg["timeouts"]["chaos_recover_seconds"], interval=2.0)
        cr.check("恢复后订单 PAID", paid_ok, str(info))
        from e2e_flows import sql_order
        row = sql_order(ctx, no)
        cr.check("paid_amount=100（消息不重复消费导致重复累加）",
                 row is not None and row["status"] == "PAID" and row["paid_amount"] == 100,
                 f"row={row}")
        ob = _outbox_event(ctx, pno)
        eid = ob[0] if ob else None
        inbox = None
        if eid:
            inbox = ctx.db.rows(
                "order_center",
                "SELECT status,count(*) FROM inbox_event WHERE event_id='{}' GROUP BY status".format(eid))
        cr.add_evidence(order_no=no, payment_no=pno, event_id=eid, inbox=inbox, order=row)
        cr.check("order-center inbox 仅一组幂等记录且 PROCESSED",
                 inbox is not None and any(r[0] == "PROCESSED" for r in inbox), f"inbox={inbox}")
        cr.finish(PASS if cr.passed else FAIL, "消费端宕机消息持久化+恢复幂等消费通过" if cr.passed else "消费端恢复后一致性失败")

    run_case(rec, "EVT-006", evt006)

    # ================= EVT-008/009/010 重试 -> DLQ DEAD -> 支付 -> Ops 重放 =================
    cr8 = rec.case("EVT-008")
    cr9 = rec.case("EVT-009")
    cr10 = rec.case("EVT-010")
    try:
        o = create_order(ctx, "admin", tag="dlq", amount=100)
        p = create_payment(ctx, o["no"], "admin", tag="dlq")
        if not o["no"] or not p["no"]:
            cr8.finish(FAIL, "DLQ 前置订单/支付构造失败")
            cr9.finish(BLOCKED, "前置失败")
            cr10.finish(BLOCKED, "前置失败")
        else:
            no, pno = o["no"], p["no"]
            eid = "E2E-DLQ-" + ctx.nid("e")[-10:]
            payload = _event_envelope(ctx, eid, "order.compensation.requested", no,
                                      payment_no=pno, amount=100)
            r = ctx.post_internal_event(eid, "order.compensation.requested", payload)
            outcome = r.json().get("outcome")
            cr8.add_evidence(event_id=eid, http=r.status, outcome=outcome, body=r.text[:200])
            cr8.check("未支付补偿请求进入重试边界（RETRY_SCHEDULED/DEAD_LETTERED）",
                      r.status == 200 and outcome in ("RETRY_SCHEDULED", "DEAD_LETTERED"),
                      f"http={r.status} body={r.text[:200]}")
            retry_rows = ctx.db.rows(
                "payment_center",
                "SELECT status,attempts FROM event_retry WHERE event_id='{}'".format(eid))
            cr8.check("event_retry 存在重试记录", len(retry_rows) >= 1, f"rows={retry_rows}")
            cr8.finish(PASS if cr8.passed else FAIL, "消费失败进入退避重试" if cr8.passed else "未进入重试边界")

            # EVT-009 等待应用 DLQ DEAD
            dlq_id = None

            def dlq_probe():
                rr = ctx.call("GET", "/api/v1/payments/operations/event-dead-letters?limit=200",
                              identity="admin")
                rows = [x for x in _as_list(rr) if x.get("eventId") == eid]
                dead = [x for x in rows if x.get("status") == "DEAD"]
                return bool(dead), [(x.get("id"), x.get("status"), x.get("retryCount")) for x in rows]

            dok, dinfo = ctx.wait_until("DLQ DEAD " + eid, dlq_probe,
                                        timeout=cfg["timeouts"]["dlq_dead_seconds"], interval=2.0)
            cr9.add_evidence(event_id=eid, dlq_wait=dinfo)
            cr9.check("重试达上限后 event_dead_letter 状态 DEAD", dok, str(dinfo))
            if dok:
                rr = ctx.call("GET", "/api/v1/payments/operations/event-dead-letters?limit=200",
                              identity="admin")
                rows = [x for x in _as_list(rr) if x.get("eventId") == eid and x.get("status") == "DEAD"]
                dlq_id = rows[0].get("id") if rows else None
            cr9.finish(PASS if cr9.passed else FAIL, "应用层死信落库可审计" if cr9.passed else "未观测到 DEAD 死信")

            # EVT-010 完成支付 -> Ops replay -> RFC 退款 -> 链路聚合
            if not dlq_id:
                cr10.finish(BLOCKED, "无 DEAD 死信 ID，重放不适用")
            else:
                pr = pay_payment(ctx, pno, "admin")
                cr10.check("DLQ 期间完成支付", pr.status == 200
                           and pr.json().get("paymentStatus") == "SUCCEEDED",
                           f"http={pr.status} body={pr.text[:160]}")
                rp = ctx.call("POST",
                              f"/api/v1/payments/operations/event-dead-letters/{dlq_id}/replay",
                              identity="admin")
                cr10.check("Ops replay 返回 REPLAYED",
                           rp.status == 200 and rp.json().get("status") == "REPLAYED",
                           f"http={rp.status} body={rp.text[:200]}")
                rok, rinfo = wait_rfc_succeeded(ctx, pno, timeout=40)
                cr10.check("重放经 MQ 消费成功并生成 RFC 退款", rok, str(rinfo))
                chain_r = ctx.call("GET", f"/api/v1/payments/operations/events/{eid}", identity="admin")
                chain = chain_r.json()
                dls = chain.get("deadLetters") or []
                retry = chain.get("retry") or {}
                cr10.check("Ops 链路：DLQ REPLAYED 且 retry PROCESSED",
                            chain_r.status == 200
                            and any(d.get("status") == "REPLAYED" for d in dls)
                            and retry.get("status") == "PROCESSED",
                            f"http={chain_r.status} dlq={[(d.get('id'), d.get('status')) for d in dls]} retry={retry.get('status')}")
                cr10.add_evidence(event_id=eid, dlq_id=dlq_id, chain=chain)
                cr10.finish(PASS if cr10.passed else FAIL, "DLQ 人工重放闭环通过" if cr10.passed else "DLQ 重放闭环失败")
    except Exception as e:  # noqa: BLE001
        import traceback
        for cr in (cr8, cr9, cr10):
            if cr.status is None:
                cr.check("DLQ 场景无未捕获异常", False, traceback.format_exc(limit=3))
                cr.finish(FAIL, "EVT DLQ 场景异常: " + repr(e))

    # ================= EVT-011 乱序旧版本消息不得覆盖聚合新状态 =================
    def evt011(cr):
        # 支付侧消费组与 OrderCancellationHandler.CONSUMER_NAME 保持一致。
        consumer = "payment-service.order-events"
        aggregate_id = "E2E-EVT011-AGG-" + ctx.nid("agg")[-10:]
        high_eid = "E2E-EVT011-H-" + ctx.nid("h")[-10:]
        low_eid = "E2E-EVT011-L-" + ctx.nid("l")[-10:]
        app_id = ctx.claim("admin", "app_id") or ctx.cfg["identities"]["admin"]["app_id"]
        tenant_id = ctx.claim("admin", "tenant_id")
        if not tenant_id:
            # 兜底：admin 令牌正常必带 tenant claim；缺失时从 order_trade 只读取一个真实租户。
            trows = ctx.db.rows(
                "order_center",
                "SELECT tenant_id,app_id FROM order_trade "
                "WHERE tenant_id IS NOT NULL ORDER BY id DESC LIMIT 1")
            if trows:
                tenant_id = trows[0][0]
                app_id = trows[0][1] or app_id
        cr.check("解析到 admin appId/tenantId 上下文", bool(app_id and tenant_id),
                 f"app_id={app_id} tenant_id={tenant_id}")
        if not (app_id and tenant_id):
            cr.finish(BLOCKED, "缺少 appId/tenantId，无法构造支付侧可消费的完整信封")
            return

        def make_envelope(eid, version):
            # 完整 V1.1 Envelope：EnvelopeCodec.decodeIncoming 同时见到 eventId、data 对象与
            # 整型 eventVersion 时走严格反序列化，顶层 aggregateId/aggregateVersion 才会保留；
            # 旧式扁平报文会被降级为 aggregateVersion=0，无法触发版本闸门。
            return {
                "eventId": eid,
                "eventType": "order.cancelled",
                "eventVersion": 1,
                "source": "e2e-evt011",
                "tenantId": tenant_id,
                "appId": app_id,
                "aggregateType": "ORDER",
                "aggregateId": aggregate_id,
                "aggregateVersion": version,
                "occurredAt": __import__("e2e_lib").now_iso(),
                "data": {
                    "eventId": eid,
                    "eventType": "order.cancelled",
                    "orderNo": aggregate_id,
                    "appId": app_id,
                    "tenantId": tenant_id,
                    "reason": "e2e EVT-011 out-of-order version probe",
                    "operator": "e2e-runner",
                },
            }

        # 1) 先投高版本 V2。选用 order.cancelled + 不存在的聚合号：
        #    OrderCancellationHandler 按 orderNo 查活跃支付单为空即直接 ACK，
        #    不产生 RFC 退款/关单等难清理副作用，仅留下 PROCESSED inbox 高水位。
        rh = ctx.post_internal_event(high_eid, "order.cancelled", make_envelope(high_eid, 2))
        high_outcome = rh.json().get("outcome")
        cr.add_evidence(aggregate_id=aggregate_id, high_event_id=high_eid, low_event_id=low_eid,
                        high_http=rh.status, high_outcome=high_outcome, high_body=rh.text[:220])
        cr.check("高版本 V2 事件 HTTP 200 且首次投递 PROCESSED",
                 rh.status == 200 and high_outcome == "PROCESSED",
                 f"http={rh.status} body={rh.text[:220]}")

        def high_probe():
            rows = ctx.db.rows(
                "payment_center",
                "SELECT status,aggregate_version FROM inbox_event "
                "WHERE consumer_name='{}' AND event_id='{}'".format(consumer, high_eid))
            ok = bool(rows) and rows[0][0] == "PROCESSED" and str(rows[0][1]) == "2"
            return ok, rows

        hok, hrows = ctx.wait_until("高版本 V2 inbox PROCESSED/v2",
                                    high_probe, timeout=30, interval=1.5)
        cr.check("payment_center.inbox_event 高版本行 PROCESSED 且 aggregate_version=2",
                 hok, f"rows={hrows}")

        # 2) 同 aggregateId、不同 event_id 再投低版本 V1：必须在业务 Handler 之前被拦截，
        #    首次 HTTP 调用即由模板返回 RETRY_SCHEDULED（失败台账独立事务已落库）。
        rl = ctx.post_internal_event(low_eid, "order.cancelled", make_envelope(low_eid, 1))
        low_outcome = rl.json().get("outcome")
        cr.add_evidence(low_http=rl.status, low_outcome=low_outcome, low_body=rl.text[:220])
        cr.check("低版本 V1 事件被受理并进入失败/重试边界（非 5xx、非 PROCESSED）",
                 rl.status == 200 and low_outcome in ("RETRY_SCHEDULED", "DEAD_LETTERED"),
                 f"http={rl.status} body={rl.text[:220]}")

        # 3) 重试调度器按退避重投，每次都重新判定且永不执行 Handler；
        #    maxAttempts=3（compose 实测约 11-13s）后写 event_dead_letter DEAD。
        def dlq_probe():
            rows = ctx.db.rows(
                "payment_center",
                "SELECT status,retry_count,failure_reason FROM event_dead_letter "
                "WHERE event_id='{}' ORDER BY id DESC".format(low_eid))
            dead = any(r[0] == "DEAD" for r in rows)
            marked = any("OUT_OF_ORDER_VERSION" in (r[2] or "") for r in rows)
            return dead and marked, rows

        dok, dlrows = ctx.wait_until(
            "低版本 V1 重试耗尽进入 DEAD 且 failure_reason 含 OUT_OF_ORDER_VERSION",
            dlq_probe, timeout=cfg["timeouts"]["dlq_dead_seconds"], interval=2.0)
        cr.add_evidence(dlq_rows=dlrows)
        cr.check("event_dead_letter 出现 DEAD 行且 failure_reason 含 OUT_OF_ORDER_VERSION",
                 dok, f"rows={dlrows}")

        # 4) SQL 联合取证：inbox 低版本始终未 PROCESSED 且 error_message 带稳定标记。
        inbox_rows = ctx.db.rows(
            "payment_center",
            "SELECT status,aggregate_version,retry_count,error_message FROM inbox_event "
            "WHERE consumer_name='{}' AND event_id='{}'".format(consumer, low_eid))
        inbox_status = inbox_rows[0][0] if inbox_rows else None
        inbox_marked = bool(inbox_rows and "OUT_OF_ORDER_VERSION" in (inbox_rows[0][3] or ""))
        cr.add_evidence(low_inbox=inbox_rows)
        cr.check("低版本 inbox 行存在、状态不是 PROCESSED 且 error_message 含标记",
                 bool(inbox_rows) and inbox_status != "PROCESSED" and inbox_marked,
                 f"rows={inbox_rows}")

        # 5) event_retry 台账：last_error 同样保留 OUT_OF_ORDER_VERSION。
        retry_rows = ctx.db.rows(
            "payment_center",
            "SELECT status,attempts,max_attempts,last_error FROM event_retry "
            "WHERE consumer_name='{}' AND event_id='{}'".format(consumer, low_eid))
        retry_marked = bool(retry_rows and "OUT_OF_ORDER_VERSION" in (retry_rows[0][3] or ""))
        cr.add_evidence(low_retry=retry_rows)
        cr.check("event_retry 存在重试记录且 last_error 含 OUT_OF_ORDER_VERSION",
                 bool(retry_rows) and retry_marked, f"rows={retry_rows}")

        # 6) Ops 事件链路端点取证（与 EVT-010 同一个 GET 聚合端点）。
        chain = ctx.call("GET", f"/api/v1/payments/operations/events/{low_eid}", identity="admin")
        chain_data = chain.json() if chain.status == 200 else {}
        chain_retry_err = ((chain_data.get("retry") or {}).get("lastError")) or ""
        chain_dlq = chain_data.get("deadLetters") or []
        chain_dlq_marked = any("OUT_OF_ORDER_VERSION" in (d.get("failureReason") or "")
                               for d in chain_dlq)
        cr.add_evidence(ops_http=chain.status, ops_retry_last_error=chain_retry_err,
                        ops_dlq=[(d.get("id"), d.get("status")) for d in chain_dlq])
        cr.check("GET /api/v1/payments/operations/events/{eid} 链路透出 OUT_OF_ORDER_VERSION",
                 chain.status == 200
                 and ("OUT_OF_ORDER_VERSION" in chain_retry_err or chain_dlq_marked),
                 f"http={chain.status} retryError={chain_retry_err[:180]} dlq={chain_dlq}")

        # 7) 高水位未被回退：同聚合恰好一条 PROCESSED（高版本 V2），低版本永远不 PROCESSED。
        agg_rows = ctx.db.rows(
            "payment_center",
            "SELECT event_id,status,aggregate_version FROM inbox_event "
            "WHERE consumer_name='{}' AND aggregate_id='{}' ORDER BY id".format(
                consumer, aggregate_id))
        processed = [r for r in agg_rows if r[1] == "PROCESSED"]
        high_intact = any(r[0] == high_eid and r[1] == "PROCESSED" and str(r[2]) == "2"
                          for r in agg_rows)
        low_not_processed = all(not (r[0] == low_eid and r[1] == "PROCESSED") for r in agg_rows)
        cr.add_evidence(aggregate_inbox=agg_rows)
        cr.check("同聚合高版本保持 PROCESSED/v2 且仅一条 PROCESSED，旧版本未覆盖新状态",
                 high_intact and len(processed) == 1 and low_not_processed,
                 f"rows={agg_rows}")

        cr.finish(PASS if cr.passed else FAIL,
                  "V2 先 PROCESSED，V1 后到被 OUT_OF_ORDER_VERSION 拦截、重试耗尽入 DLQ，高水位未回退"
                  if cr.passed else "乱序版本拦截或取证不完整")

    run_case(rec, "EVT-011", evt011)
