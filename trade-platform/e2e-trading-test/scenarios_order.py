# -*- coding: utf-8 -*-
"""订单中心场景：P-004 无库存依赖下单支付闭环、P-009 幂等重放。"""
from __future__ import annotations

from e2e_lib import PASS, FAIL
from e2e_flows import (
    run_case, create_order, create_payment, pay_payment, wait_order_status,
    sql_order, paid_bundle,
)


def run_order(ctx, rec, cfg):
    # ---- P-004 下单 -> 支付 -> PAID 主链路（系统无库存中心，不做库存预占） ----
    def p004(cr):
        o = create_order(ctx, "admin", tag="p004", amount=100)
        cr.check("POST /orders 返回 201 与 orderNo", o["status"] == 201 and bool(o["no"]),
                 f"http={o['status']} body={o['r'].text[:240]}")
        if not o["no"]:
            cr.finish(FAIL, "下单失败")
            return
        cr.add_evidence(order_no=o["no"], order_status=o["data"].get("status"),
                        payable=(o["data"].get("amount") or {}).get("payableAmount"))
        row = sql_order(ctx, o["no"])
        cr.check("order_trade 落库且初始 CREATED",
                 row is not None and row["status"] == "CREATED" and row["payable_amount"] == 100,
                 f"row={row}")

        p = create_payment(ctx, o["no"], "admin", tag="p004")
        cr.check("创建支付单 201 与 paymentNo", p["status"] == 201 and bool(p["no"]),
                 f"http={p['status']} body={p['r'].text[:240]}")
        if not p["no"]:
            cr.finish(FAIL, "支付单创建失败")
            return
        pr = pay_payment(ctx, p["no"], "admin")
        cr.check("MOCK 支付动作返回 SUCCEEDED",
                 pr.status == 200 and pr.json().get("paymentStatus") == "SUCCEEDED",
                 f"http={pr.status} body={pr.text[:200]}")
        ok, info = wait_order_status(ctx, o["no"], "PAID", "admin",
                                     timeout=cfg["timeouts"]["order_paid_seconds"])
        cr.check("订单经事件驱动最终 PAID", ok, str(info))
        final = sql_order(ctx, o["no"])
        cr.add_evidence(payment_no=p["no"], final_order=final, paid_wait=info)
        cr.check("落库 paid_amount=100 且 paid_at 非空",
                 final is not None and final["status"] == "PAID"
                 and final["paid_amount"] == 100 and bool(final["paid_at"]),
                 f"row={final}")
        cr.finish(PASS if cr.passed else FAIL,
                  "下单-支付-事件回写 PAID 闭环通过" if cr.passed else "订单主链路存在断点")

    run_case(rec, "P-004", p004)

    # ---- P-009 同一 Idempotency-Key + 逐字节同体重放返回同一单号 ----
    def p009(cr):
        o = create_order(ctx, "admin", tag="p009", amount=100)
        cr.check("首次下单成功", o["status"] == 201 and bool(o["no"]),
                 f"http={o['status']} body={o['r'].text[:220]}")
        if not o["no"]:
            cr.finish(FAIL, "首次下单失败")
            return
        # 逐字节一致重放：复用同一 body 对象（json.dumps 结果一致）与同一 key
        r2 = ctx.call("POST", "/api/v1/orders", identity="admin", body=o["body"], idem=o["idem"])
        d2 = r2.json()
        cr.add_evidence(first_no=o["no"], replay_http=r2.status, replay_no=d2.get("orderNo"),
                        idem_key=o["idem"])
        cr.check("重放返回 200/201 且同一 orderNo",
                 r2.status in (200, 201) and d2.get("orderNo") == o["no"],
                 f"http={r2.status} body={r2.text[:220]}")
        # 同 key 但不同 body（金额变化）应被幂等冲突拒绝，避免键复用篡改
        tampered = dict(o["body"])
        tampered["amount"] = dict(o["body"]["amount"])
        tampered["amount"]["payableAmount"] = 999
        tampered["amount"]["totalAmount"] = 999
        r3 = ctx.call("POST", "/api/v1/orders", identity="admin", body=tampered, idem=o["idem"])
        cr.check("同键不同体被拒绝(409/422/400)", r3.status in (400, 409, 422),
                 f"http={r3.status} body={r3.text[:200]}")
        # DB 仅一条
        cnt = ctx.db.scalar(
            "order_center",
            f"SELECT count(*) FROM order_trade WHERE biz_order_no='{o['body']['bizOrderNo']}'")
        cr.check("同 bizOrderNo 仅一条订单", str(cnt) == "1", f"count={cnt}")
        cr.finish(PASS if cr.passed else FAIL,
                  "幂等键重放返回原单且冲突体被拒" if cr.passed else "幂等语义不符合预期")

    run_case(rec, "P-009", p009)


def run_inventory(ctx, rec, cfg):
    """
    INV-007（唯一可自动化的库存组用例）：当前平台没有库存域，全链路本就不做库存操作，
    以真实“下单->支付->PAID”证明无库存依赖交易闭环可用；其余 INV-* 由 catalog 种子为 BLOCKED。
    """
    def inv007(cr):
        b = paid_bundle(ctx, "admin", tag="inv007", amount=100)
        cr.check("无库存模式下下单-支付-订单 PAID 成功", b.get("ok") is True, b.get("error", ""))
        if b.get("ok"):
            row = sql_order(ctx, b["order"]["no"])
            cr.check("订单 PAID 且 paid_amount=100（无任何库存副作用依赖）",
                     row is not None and row["status"] == "PAID" and row["paid_amount"] == 100,
                     f"row={row}")
            cr.add_evidence(order_no=b["order"]["no"], payment_no=b["payment"]["no"])
        cr.finish(PASS if cr.passed else FAIL,
                  "无库存依赖交易闭环通过（库存中心缺失，其余库存用例 BLOCKED）" if cr.passed
                  else "无库存模式交易闭环失败")

    run_case(rec, "INV-007", inv007)
