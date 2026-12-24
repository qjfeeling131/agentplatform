# -*- coding: utf-8 -*-
"""
跨服务数据一致性 SQL 核对。

全部通过 `docker exec eap-postgres-1 psql` 只读 SELECT 完成；
任何单项核对自身异常都转换为 result=ERROR/ok=False，绝不中断 runner。
核对范围限定本轮 run 产生的 order_no/payment_no（ctx.state 收集），避免历史数据噪声。
"""
from __future__ import annotations

from typing import Any

from e2e_lib import OUTBOX_DONE_STATUSES


def _q(ctx: Any, db: str, sql: str) -> list[list[str]]:
    return ctx.db.rows(db, sql)


def _ids_sql(values: list[str]) -> str:
    return ",".join("'" + str(v).replace("'", "''") + "'" for v in values)


def run_consistency(ctx: Any, cfg: dict[str, Any]) -> list[dict[str, Any]]:
    items: list[dict[str, Any]] = []

    def add(name: str, db: str, ok: bool, result: str, detail: Any) -> None:
        items.append({"name": name, "db": db, "ok": bool(ok),
                      "result": result, "detail": str(detail)[:1200]})

    if not ctx.db.docker_available():
        add("PostgreSQL/psql 取证通道", "eap-postgres-1", True, "SKIPPED",
            "docker 不可用，跳过全部 SQL 一致性核对（HTTP 用例结果不受影响）")
        return items

    order_nos = list(dict.fromkeys(ctx.state.get("order_nos", [])))
    payment_nos = list(dict.fromkeys(ctx.state.get("payment_nos", [])))

    if not order_nos:
        add("本轮订单样本", "order_center", True, "SKIPPED", "未收集到本轮 order_no（可能登录/下单全部失败）")
        return items

    oids = _ids_sql(order_nos)

    # 1. 订单金额守恒：order_trade.paid/refunded == 支付单成功金额/退款成功汇总
    try:
        orders = _q(ctx, "order_center",
                    "SELECT order_no,status,payable_amount,paid_amount,refunded_amount "
                    f"FROM order_trade WHERE order_no IN ({oids})")
        pays = _q(ctx, "payment_center",
                  "SELECT order_no, "
                  "coalesce(sum(CASE WHEN status='SUCCEEDED' THEN amount ELSE 0 END),0), "
                  "coalesce(sum(refunded_amount),0) "
                  f"FROM payment_order WHERE order_no IN ({oids}) GROUP BY order_no")
        refs = _q(ctx, "payment_center",
                  "SELECT order_no, coalesce(sum(refund_amount),0) FROM refund_order "
                  f"WHERE status='SUCCEEDED' AND order_no IN ({oids}) GROUP BY order_no")
        pay_map = {r[0]: (int(r[1] or 0), int(r[2] or 0)) for r in pays}
        ref_map = {r[0]: int(r[1] or 0) for r in refs}
        mismatches = []
        checked = 0
        for no, status, payable, paid, refunded in orders:
            if status not in ("PAID", "PARTIALLY_REFUNDED", "REFUNDED"):
                continue  # 未支付/已取消订单不参与金额守恒
            checked += 1
            paid = int(paid or 0)
            refunded = int(refunded or 0)
            p_paid, p_refunded_col = pay_map.get(no, (0, 0))
            r_sum = ref_map.get(no, 0)
            if paid != p_paid:
                mismatches.append(f"{no}: order.paid={paid} vs payment成功汇总={p_paid}")
            if refunded != r_sum:
                mismatches.append(f"{no}: order.refunded={refunded} vs refund成功汇总={r_sum}")
        add("订单-支付-退款金额守恒", "order_center+payment_center",
            not mismatches, "PASS" if not mismatches else "FAIL",
            f"核对已支付类订单 {checked} 笔；" + ("全部一致" if not mismatches else "; ".join(mismatches[:8])))
    except Exception as e:  # noqa: BLE001
        add("订单-支付-退款金额守恒", "order_center+payment_center", False, "ERROR", repr(e))

    # 2. payment outbox 最终投递完成（DISPATCHED；本轮支付单）。relay 为轮询实现，给短暂收敛窗口。
    try:
        if payment_nos:
            likes = " OR ".join("payload LIKE '%" + p.replace("'", "''") + "%'" for p in payment_nos)

            def probe_pay_outbox():
                rows = _q(ctx, "payment_center",
                          "SELECT event_type,status,count(*) FROM payment_outbox_event "
                          f"WHERE {likes} GROUP BY event_type,status ORDER BY event_type,status")
                stuck = [r for r in rows if r[1] not in OUTBOX_DONE_STATUSES]
                return not stuck, (rows, stuck)

            settled, val = ctx.wait_until("payment outbox 收敛到 DISPATCHED",
                                          probe_pay_outbox, timeout=20, interval=2)
            rows, stuck = val if isinstance(val, tuple) and len(val) == 2 else ([], [])
            add("支付 Outbox 事件全部投递完成(DISPATCHED)", "payment_center",
                settled, "PASS" if settled else "FAIL",
                f"分布={rows}" + ("" if settled else f"；等待 20s 后仍滞留={stuck}"))
        else:
            add("支付 Outbox 事件全部投递完成(DISPATCHED)", "payment_center", True, "SKIPPED", "无支付单样本")
    except Exception as e:  # noqa: BLE001
        add("支付 Outbox 事件全部投递完成(DISPATCHED)", "payment_center", False, "ERROR", repr(e))

    # 3. order outbox 最终投递完成 DISPATCHED（本轮订单；aggregate_id 与 payload 双保险匹配）
    try:
        clauses = " OR ".join(
            "(aggregate_id='{n}' OR payload LIKE '%{n}%')".format(n=n.replace("'", "''"))
            for n in order_nos)
        def probe_order_outbox():
            rows = _q(ctx, "order_center",
                      "SELECT event_type,status,count(*) FROM order_outbox_event "
                      f"WHERE {clauses} GROUP BY event_type,status ORDER BY event_type,status")
            stuck = [(et, st, cnt) for et, st, cnt in rows if st not in OUTBOX_DONE_STATUSES]
            return not stuck, (rows, stuck)

        settled, val = ctx.wait_until("order outbox 收敛到 DISPATCHED",
                                      probe_order_outbox, timeout=20, interval=2)
        rows, stuck = val if isinstance(val, tuple) and len(val) == 2 else ([], [])
        add("订单 Outbox 事件全部投递完成(DISPATCHED)", "order_center",
            settled, "PASS" if settled else "FAIL",
            f"分布={rows[:20]}" + ("" if settled else f"；等待 20s 后仍滞留={stuck}"))
    except Exception as e:  # noqa: BLE001
        add("订单 Outbox 事件全部投递完成(DISPATCHED)", "order_center", False, "ERROR", repr(e))

    # 4. 幂等 COUNT：同 bizOrderNo 仅一条订单；同订单同渠道支付单不重复
    try:
        dup_orders = _q(ctx, "order_center",
                        "SELECT biz_order_no,count(*) FROM order_trade WHERE order_no IN "
                        f"({oids}) GROUP BY biz_order_no HAVING count(*)>1")
        dup_pays = _q(ctx, "payment_center",
                      "SELECT order_no,channel_code,count(*) FROM payment_order WHERE order_no IN "
                      f"({oids}) GROUP BY order_no,channel_code HAVING count(*)>1")
        ok = not dup_orders and not dup_pays
        add("订单/支付业务幂等 COUNT", "order_center+payment_center", ok,
            "PASS" if ok else "FAIL",
            f"重复 bizOrderNo={dup_orders}；同单同渠道重复支付={dup_pays}")
    except Exception as e:  # noqa: BLE001
        add("订单/支付业务幂等 COUNT", "order_center+payment_center", False, "ERROR", repr(e))

    # 5. 渠道通知幂等：本轮 notification_id 无重复行
    try:
        rid = ctx.run_id.replace("'", "''")
        dup_ntf = _q(ctx, "payment_center",
                     "SELECT notification_id,count(*) FROM payment_notification "
                     f"WHERE notification_id LIKE '%{rid}%' GROUP BY notification_id HAVING count(*)>1")
        total = _q(ctx, "payment_center",
                   f"SELECT count(*) FROM payment_notification WHERE notification_id LIKE '%{rid}%'")
        add("渠道通知 notification_id 唯一", "payment_center", not dup_ntf,
            "PASS" if not dup_ntf else "FAIL",
            f"本轮通知 {total[0][0] if total else 0} 条；重复={dup_ntf}")
    except Exception as e:  # noqa: BLE001
        add("渠道通知 notification_id 唯一", "payment_center", False, "ERROR", repr(e))

    # 6. Inbox 幂等：本轮事件在每个 consumer 下无重复 event_id
    try:
        rid = ctx.run_id.replace("'", "''")
        dup_inbox_p = _q(ctx, "payment_center",
                         "SELECT consumer_name,event_id,count(*) FROM inbox_event "
                         f"WHERE event_id LIKE '%{rid}%' GROUP BY consumer_name,event_id HAVING count(*)>1")
        dup_inbox_o = _q(ctx, "order_center",
                         "SELECT consumer_name,event_id,count(*) FROM inbox_event "
                         f"WHERE event_id LIKE '%{rid}%' GROUP BY consumer_name,event_id HAVING count(*)>1")
        ok = not dup_inbox_p and not dup_inbox_o
        add("Inbox event_id 消费幂等", "payment_center+order_center", ok,
            "PASS" if ok else "FAIL",
            f"payment重复={dup_inbox_p}；order重复={dup_inbox_o}")
    except Exception as e:  # noqa: BLE001
        add("Inbox event_id 消费幂等", "payment_center+order_center", False, "ERROR", repr(e))

    # 7. 订单金额快照与明细合计一致（order_item 汇总 = payable）
    try:
        rows = _q(ctx, "order_center",
                  "SELECT o.order_no,o.payable_amount,coalesce(sum(i.total_amount),0) "
                  "FROM order_trade o LEFT JOIN order_item i ON i.order_no=o.order_no "
                  f"WHERE o.order_no IN ({oids}) GROUP BY o.order_no,o.payable_amount")
        bad = [(no, pay, items) for no, pay, items in rows if int(pay or 0) != int(items or 0)]
        add("订单明细合计=应付金额（快照完整性）", "order_center", not bad,
            "PASS" if not bad else "FAIL",
            f"核对 {len(rows)} 单；不一致={bad[:8]}")
    except Exception as e:  # noqa: BLE001
        add("订单明细合计=应付金额（快照完整性）", "order_center", False, "ERROR", repr(e))

    return items
