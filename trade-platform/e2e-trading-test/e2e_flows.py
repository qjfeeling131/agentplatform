# -*- coding: utf-8 -*-
"""
e2e-trading-test 共享业务流程库。

把 e2e.md 场景中反复出现的“下单 / 支付 / 回调 / 退款 / 取消 / SQL 取证”封装为
确定性 helper。所有函数只依赖 e2e_lib.Ctx（真实 HTTP + docker exec psql），
不做任何结果美化：调用方用返回的 Resp / 字典自行断言并记录证据。
"""
from __future__ import annotations

import json
import time
import traceback
from typing import Any, Callable, Optional

from e2e_lib import FAIL, future_iso

# --------------------------------------------------------------------------- #
# SQL 列映射（与 V1/V2 migration 核实一致；显式列序，避免 `|` 错位）
# --------------------------------------------------------------------------- #

ORDER_COLUMNS = [
    "order_no", "app_id", "tenant_id", "biz_order_no", "currency",
    "total_amount", "discount_amount", "payable_amount", "paid_amount",
    "refunded_amount", "status", "version",
    "compensation_status", "compensation_refund_no", "paid_at",
]

PAYMENT_COLUMNS = [
    "payment_no", "order_no", "app_id", "tenant_id", "merchant_id",
    "channel_code", "currency", "amount", "refunded_amount", "status",
    "recovery_attempts", "last_recovery_at", "version",
]

REFUND_COLUMNS = [
    "refund_no", "payment_no", "order_no", "app_id", "tenant_id",
    "merchant_id", "channel_code", "currency", "refund_amount", "status",
    "channel_refund_no", "fail_reason",
]


def _row_to_dict(row: list[str], columns: list[str]) -> dict[str, Any]:
    out: dict[str, Any] = {}
    for i, col in enumerate(columns):
        val = row[i] if i < len(row) else ""
        if col in ("total_amount", "discount_amount", "payable_amount", "paid_amount",
                   "refunded_amount", "amount", "refund_amount", "recovery_attempts", "version"):
            try:
                val = int(val) if val not in ("", None) else 0
            except (TypeError, ValueError):
                pass
        out[col] = val
    return out


def sql_order(ctx: Any, order_no: str) -> Optional[dict[str, Any]]:
    rows = ctx.db.rows(
        "order_center",
        "SELECT {} FROM order_trade WHERE order_no='{}'".format(
            ",".join(ORDER_COLUMNS), order_no.replace("'", "''")))
    return _row_to_dict(rows[0], ORDER_COLUMNS) if rows else None


def sql_payment(ctx: Any, payment_no: str) -> Optional[dict[str, Any]]:
    rows = ctx.db.rows(
        "payment_center",
        "SELECT {} FROM payment_order WHERE payment_no='{}'".format(
            ",".join(PAYMENT_COLUMNS), payment_no.replace("'", "''")))
    return _row_to_dict(rows[0], PAYMENT_COLUMNS) if rows else None


def sql_refund(ctx: Any, refund_no: str) -> Optional[dict[str, Any]]:
    rows = ctx.db.rows(
        "payment_center",
        "SELECT {} FROM refund_order WHERE refund_no='{}'".format(
            ",".join(REFUND_COLUMNS), refund_no.replace("'", "''")))
    return _row_to_dict(rows[0], REFUND_COLUMNS) if rows else None


def sql_scalar(ctx: Any, db: str, sql: str) -> Optional[str]:
    return ctx.db.scalar(db, sql)


# --------------------------------------------------------------------------- #
# 订单
# --------------------------------------------------------------------------- #

def build_order_body(ctx: Any, tag: str, *, amount: int = 100, quantity: int = 1,
                     unit_amount: Optional[int] = None, total_amount: Optional[int] = None,
                     biz_item_id: Optional[str] = None, name: str = "E2E取证商品",
                     biz_order_no: Optional[str] = None, external_user: str = "u-e2e-001",
                     expire: Optional[str] = None, discount: int = 0,
                     extra_items: Optional[list[dict[str, Any]]] = None,
                     catalog: bool = False, channel_code: str = "WEB",
                     quote_id: Optional[str] = None, product_id: Optional[str] = None,
                     sku_id: Optional[str] = None
                     ) -> tuple[dict[str, Any], str]:
    """构造标准订单请求体（金额单位：分）。返回 (body, nid)。

    catalog=False（默认）时生成的 body 与历史结构逐字段一致（不新增任何 null 字段）；
    catalog=True 时追加 catalogVerification 开关，并在明细上携带 skuId/productId，
    供 order-service 下单前调用商品中心做可售/授权/SKU 归属/服务端核价强校验。
    """
    nid = ctx.nid(tag)
    unit = amount if unit_amount is None else unit_amount
    total = amount * quantity if total_amount is None else total_amount
    item = {
        "bizItemId": biz_item_id or ("sku-" + nid[-12:].lower()),
        "name": name,
        "quantity": quantity,
        "unitAmount": unit,
        "totalAmount": total,
    }
    if catalog:
        # 显式目录核价路径：skuId 缺省回退为 bizItemId（兼容以 SKU 编码作为 bizItemId 的调用）。
        item["skuId"] = sku_id or item["bizItemId"]
        if product_id:
            item["productId"] = product_id
    items = [item] + (extra_items or [])
    body = {
        "bizType": "AGENT_SERVICE",
        "bizOrderNo": biz_order_no or ("E2E-" + nid),
        "externalUserId": external_user,
        "currency": "CNY",
        "amount": {
            "totalAmount": amount if total_amount is None else total_amount,
            "discountAmount": discount,
            "payableAmount": amount if total_amount is None else total_amount - discount,
        },
        "items": items,
        "expireAt": expire or future_iso(30),
    }
    if catalog:
        verification: dict[str, Any] = {"enabled": True, "channelCode": channel_code or "WEB"}
        if quote_id:
            verification["quoteId"] = quote_id
        body["catalogVerification"] = verification
    return body, nid


def create_order(ctx: Any, identity: str = "admin", *, tag: str = "ord",
                 idem: Optional[str] = None, **kw: Any) -> dict[str, Any]:
    body, nid = build_order_body(ctx, tag, **kw)
    idem_key = idem or ("IDEM-O-" + nid)
    r = ctx.call("POST", "/api/v1/orders", identity=identity, body=body, idem=idem_key)
    data = r.json()
    no = data.get("orderNo")
    if no:
        ctx.state.setdefault("order_nos", []).append(no)
    return {"r": r, "status": r.status, "no": no, "body": body, "idem": idem_key, "data": data}


def get_order(ctx: Any, order_no: str, identity: str = "admin") -> dict[str, Any]:
    r = ctx.call("GET", f"/api/v1/orders/{order_no}", identity=identity)
    return {"r": r, "status": r.status, "data": r.json()}


def cancel_order(ctx: Any, order_no: str, identity: str = "admin",
                 reason: str = "E2E 取消取证", operator: str = "e2e-runner") -> Any:
    return ctx.call("POST", f"/api/v1/orders/{order_no}/cancel", identity=identity,
                     body={"reason": reason, "operator": operator})


def wait_order_status(ctx: Any, order_no: str, expected: str, identity: str = "admin",
                      timeout: Optional[int] = None) -> tuple[bool, Any]:
    timeout = timeout or ctx.cfg["timeouts"]["order_paid_seconds"]

    def probe() -> tuple[bool, Any]:
        g = get_order(ctx, order_no, identity)
        st = g["data"].get("status")
        return st == expected, f"http={g['status']} status={st}"

    return ctx.wait_until(f"订单 {order_no} -> {expected}", probe, timeout=timeout)


def wait_order_refunded_amount(ctx: Any, order_no: str, min_refunded: int,
                               identity: str = "admin", timeout: int = 30
                               ) -> tuple[bool, Any]:
    def probe() -> tuple[bool, Any]:
        g = get_order(ctx, order_no, identity)
        amt = g["data"].get("amount") or {}
        val = amt.get("refundedAmount") or 0
        return val >= min_refunded, f"refundedAmount={val} expect>={min_refunded} orderStatus={g['data'].get('status')}"

    return ctx.wait_until(f"订单 {order_no} 已退>={min_refunded}", probe, timeout=timeout)


# --------------------------------------------------------------------------- #
# 支付
# --------------------------------------------------------------------------- #

def create_payment(ctx: Any, order_no: str, identity: str = "admin", *,
                   tag: str = "pay", idem: Optional[str] = None) -> dict[str, Any]:
    idem_key = idem or ("IDEM-P-" + ctx.nid(tag))
    body = {"orderNo": order_no, "channelCode": "MOCK", "paymentMethod": "BALANCE",
            "terminal": "H5", "clientIp": "127.0.0.1"}
    r = ctx.call("POST", "/api/v1/payments", identity=identity, body=body, idem=idem_key)
    data = r.json()
    pno = data.get("paymentNo")
    if pno:
        ctx.state.setdefault("payment_nos", []).append(pno)
    return {"r": r, "status": r.status, "no": pno, "body": body, "idem": idem_key, "data": data}


def pay_payment(ctx: Any, payment_no: str, identity: str = "admin") -> Any:
    return ctx.call("POST", f"/api/v1/payments/{payment_no}/pay", identity=identity,
                    body={"paymentMethod": "BALANCE", "terminal": "H5", "clientIp": "127.0.0.1"})


def close_payment(ctx: Any, payment_no: str, identity: str = "admin",
                  reason: str = "E2E 用户取消付款") -> Any:
    return ctx.call("POST", f"/api/v1/payments/{payment_no}/close", identity=identity,
                    body={"reason": reason})


def get_payment(ctx: Any, payment_no: str, identity: str = "admin") -> dict[str, Any]:
    r = ctx.call("GET", f"/api/v1/payments/{payment_no}", identity=identity)
    return {"r": r, "status": r.status, "data": r.json()}


def wait_payment_status(ctx: Any, payment_no: str, expected: str, identity: str = "admin",
                        timeout: int = 30) -> tuple[bool, Any]:
    def probe() -> tuple[bool, Any]:
        g = get_payment(ctx, payment_no, identity)
        st = g["data"].get("status")
        return st == expected, f"http={g['status']} status={st}"

    return ctx.wait_until(f"支付单 {payment_no} -> {expected}", probe, timeout=timeout)


def paid_bundle(ctx: Any, identity: str = "admin", tag: str = "paid", *,
                amount: int = 100, pay: bool = True, wait_paid: bool = True,
                timeout: Optional[int] = None) -> dict[str, Any]:
    """创建订单 -> 创建支付 -> (可选)同步支付 -> 等订单 PAID 的一体化前置。"""
    out: dict[str, Any] = {"ok": False, "identity": identity, "amount": amount}
    try:
        o = create_order(ctx, identity, tag=tag, amount=amount)
        out["order"] = o
        if not o["no"]:
            out["error"] = f"下单失败 http={o['status']} body={o['r'].text[:220]}"
            return out
        p = create_payment(ctx, o["no"], identity, tag=tag)
        out["payment"] = p
        if not p["no"]:
            out["error"] = f"创建支付失败 http={p['status']} body={p['r'].text[:220]}"
            return out
        if pay:
            pr = pay_payment(ctx, p["no"], identity)
            out["pay_resp"] = pr
            pay_status = pr.json().get("paymentStatus")
            out["pay_status"] = pay_status
            if pr.status != 200 or pay_status != "SUCCEEDED":
                out["error"] = f"支付动作失败 http={pr.status} payStatus={pay_status} body={pr.text[:220]}"
                return out
            if wait_paid:
                ok, info = wait_order_status(ctx, o["no"], "PAID", identity,
                                             timeout=timeout or ctx.cfg["timeouts"]["order_paid_seconds"])
                out["paid_wait"] = info
                if not ok:
                    out["error"] = f"订单未在超时内 PAID: {info}"
                    return out
        out["ok"] = True
        return out
    except Exception as e:  # noqa: BLE001
        out["error"] = f"paid_bundle 异常: {e!r}"
        return out


# --------------------------------------------------------------------------- #
# 退款
# --------------------------------------------------------------------------- #

def create_refund(ctx: Any, payment_no: str, amount: int, identity: str = "admin", *,
                  reason: Optional[str] = None, idem: Optional[str] = None,
                  tag: str = "refund") -> dict[str, Any]:
    idem_key = idem or ("IDEM-R-" + ctx.nid(tag))
    body = {"paymentNo": payment_no, "refundAmount": amount,
            "reason": reason or f"E2E 退款 {amount} 分"}
    r = ctx.call("POST", "/api/v1/refunds", identity=identity, body=body, idem=idem_key)
    data = r.json()
    rno = data.get("refundNo")
    if rno:
        ctx.state.setdefault("refund_nos", []).append(rno)
    return {"r": r, "status": r.status, "no": rno, "body": body, "idem": idem_key, "data": data}


def list_refunds(ctx: Any, payment_no: str, identity: str = "admin") -> list[dict[str, Any]]:
    r = ctx.call("GET", f"/api/v1/refunds?paymentNo={payment_no}&size=100", identity=identity)
    # 兼容 PageView {"items":[...]}、裸数组、Resp 包装的 {"_raw":[...]} 三种形态
    try:
        data = json.loads(r.text)
    except Exception:  # noqa: BLE001
        data = r.json()
    if isinstance(data, list):
        items = data
    elif isinstance(data, dict) and "_raw" in data:
        items = data.get("_raw") or []
    elif isinstance(data, dict):
        items = data.get("items") or []
    else:
        items = []
    return [x for x in items if isinstance(x, dict)]


def wait_refund_status(ctx: Any, refund_no: str, expected: str = "SUCCEEDED",
                       identity: str = "admin", timeout: int = 30) -> tuple[bool, Any]:
    def probe() -> tuple[bool, Any]:
        r = ctx.call("GET", f"/api/v1/refunds/{refund_no}", identity=identity)
        st = r.json().get("status")
        return st == expected, f"http={r.status} status={st}"

    return ctx.wait_until(f"退款单 {refund_no} -> {expected}", probe, timeout=timeout)


def wait_rfc_succeeded(ctx: Any, payment_no: str, identity: str = "admin",
                        timeout: int = 35) -> tuple[bool, Any]:
    def probe() -> tuple[bool, Any]:
        items = list_refunds(ctx, payment_no, identity)
        rfcs = [x for x in items if str(x.get("refundNo", "")).startswith("RFC-")]
        ok = any(x.get("status") == "SUCCEEDED" for x in rfcs)
        return ok, f"rfc={[(x.get('refundNo'), x.get('status')) for x in rfcs]}"

    return ctx.wait_until(f"RFC 退款成功 {payment_no}", probe, timeout=timeout, interval=1.5)


def get_compensation(ctx: Any, order_no: str, identity: str = "admin") -> dict[str, Any]:
    r = ctx.call("GET", f"/api/v1/orders/operations/compensations/{order_no}", identity=identity)
    return {"status": r.status, "data": r.json(), "text": r.text}


def wait_compensation_refunded(ctx: Any, order_no: str, refund_no: str,
                               identity: str = "admin", timeout: int = 25) -> tuple[bool, Any]:
    def probe() -> tuple[bool, Any]:
        c = get_compensation(ctx, order_no, identity)
        d = c["data"]
        ok = c["status"] == 200 and d.get("status") == "REFUNDED" and d.get("refundNo") == refund_no
        return ok, f"http={c['status']} comp={d}"

    return ctx.wait_until(f"补偿视图 REFUNDED {order_no}", probe, timeout=timeout)


# --------------------------------------------------------------------------- #
# 渠道回调
# --------------------------------------------------------------------------- #

def callback_payload(ctx: Any, merchant_id: str, payment_no: str, amount: int, *,
                     status: str = "SUCCESS", notification_id: Optional[str] = None,
                     refund_no: Optional[str] = None, channel_refund_no: Optional[str] = None,
                     channel_trade_no: Optional[str] = None, currency: str = "CNY"
                     ) -> dict[str, Any]:
    return {
        "notificationId": notification_id or ctx.nid("ntf"),
        "merchantId": merchant_id,
        "paymentNo": payment_no,
        "refundNo": refund_no,
        "channelTradeNo": channel_trade_no or ("MOCKT-" + ctx.nid("ct")[-10:]),
        "channelRefundNo": channel_refund_no,
        "status": status,
        "amount": amount,
        "currency": currency,
        "occurredAt": future_iso(0),
    }


def send_callback(ctx: Any, payload: dict[str, Any], *, secret: Optional[str] = None,
                  bad_signature: bool = False) -> Any:
    return ctx.post_channel_callback("MOCK", payload, secret=secret,
                                     bad_signature=bad_signature)


# --------------------------------------------------------------------------- #
# 商品中心最小构建（P-001/P-002/P-010 与 P-006/7/8 共用）
# --------------------------------------------------------------------------- #

def build_published_product(ctx: Any, identity: str = "admin", *, tag: str = "prd",
                            price: int = 10000, with_grant: bool = True,
                            app_id_for_grant: Optional[str] = None) -> dict[str, Any]:
    """完整构建 类目->商品->SKU->价表->价格->规则->上架->授权->渠道可见。"""
    out: dict[str, Any] = {"ok": False}
    uniq = ctx.nid(tag)
    try:
        # 1. 类目
        r = ctx.call("POST", "/api/v1/categories", identity=identity,
                     body={"categoryCode": "CAT-" + uniq[-16:],
                           "categoryName": "E2E类目-" + uniq[-8:], "sortOrder": 1})
        cat_id = r.json().get("categoryId")
        out["category_id"] = cat_id
        if r.status != 201 or not cat_id:
            out["error"] = f"类目失败 {r.status} {r.text[:180]}"
            return out

        # 2. 商品
        pbody = {"name": "E2E商品-" + uniq[-10:], "description": "e2e-trading-test " + uniq,
                 "categoryId": cat_id, "productType": "PHYSICAL", "brandName": "E2EBrand"}
        r = ctx.call("POST", "/api/v1/products", identity=identity, body=pbody,
                     idem="IDEM-PRD-" + uniq)
        pid = r.json().get("productId")
        out["product_id"] = pid
        out["product_body"] = pbody
        if r.status != 201 or not pid:
            out["error"] = f"商品失败 {r.status} {r.text[:180]}"
            return out

        # 3. SKU
        r = ctx.call("POST", f"/api/v1/products/{pid}/skus", identity=identity,
                     body={"skuCode": "SKU-" + uniq[-14:], "skuName": "E2E规格",
                           "specs": {"颜色": "黑"}, "barcode": "69" + uniq[-12:].replace("-", ""),
                           "weightGram": 100})
        sku_id = r.json().get("skuId")
        out["sku_id"] = sku_id
        if r.status != 201 or not sku_id:
            out["error"] = f"SKU失败 {r.status} {r.text[:180]}"
            return out

        # 4. 价表 + 价格
        list_code = "LST-" + uniq[-14:]
        r = ctx.call("POST", "/api/v1/price-lists", identity=identity,
                     body={"priceListCode": list_code, "name": "E2E价表-" + uniq[-8:],
                           "currency": "CNY", "channelCode": "WEB", "status": "ACTIVE"})
        list_id = r.json().get("priceListId")
        out["price_list_id"] = list_id
        out["price_list_code"] = list_code
        if r.status != 201 or not list_id:
            out["error"] = f"价表失败 {r.status} {r.text[:180]}"
            return out

        r = ctx.call("POST", f"/api/v1/price-lists/{list_id}/prices", identity=identity,
                     body={"skuId": sku_id, "basePrice": price, "listPrice": int(price * 1.29),
                           "salePrice": price})
        out["price_resp"] = r.status
        if r.status not in (200, 201):
            out["error"] = f"价格写入失败 {r.status} {r.text[:180]}"
            return out

        # 5. 阶梯规则 + 校验 + 发布
        r = ctx.call("POST", "/api/v1/price-rules", identity=identity,
                     body={"ruleCode": "RUL-" + uniq[-14:], "name": "E2E阶梯",
                           "ruleType": "LADDER", "priority": 100,
                           "conditions": {"channelCode": "WEB"},
                           "tiers": [
                               {"minQty": 1, "maxQty": 10, "calculationType": "FIXED_PRICE", "price": price},
                               {"minQty": 10, "maxQty": None, "calculationType": "FIXED_PRICE", "price": price - 1000},
                           ]})
        rule_id = r.json().get("ruleId")
        out["rule_id"] = rule_id
        if r.status != 201 or not rule_id:
            out["error"] = f"规则失败 {r.status} {r.text[:180]}"
            return out
        rv = ctx.call("POST", f"/api/v1/price-rules/{rule_id}/validate", identity=identity, body={})
        out["rule_valid"] = rv.json().get("valid")
        rp = ctx.call("POST", f"/api/v1/price-rules/{rule_id}/publish", identity=identity, body={})
        out["rule_status"] = rp.json().get("status")

        # 6. 商品生命周期
        for action in ("submit-review", "approve", "publish"):
            rr = ctx.call("POST", f"/api/v1/products/{pid}/{action}", identity=identity,
                          body={"comment": "e2e " + action})
            if rr.status != 200:
                out["error"] = f"商品动作 {action} 失败 {rr.status} {rr.text[:180]}"
                return out

        # 7. 授权 + 渠道可见
        if with_grant:
            target_app = app_id_for_grant or ctx.claim(identity, "app_id")
            r = ctx.call("POST", "/api/v1/product-grants", identity=identity,
                         body={"productId": pid, "channelCode": "WEB", "appId": target_app,
                               "permissionType": "SELL"})
            out["grant_id"] = r.json().get("grantId")
            out["grant_status"] = r.json().get("status")
            out["grant_http"] = r.status
            if r.status != 201:
                out["error"] = f"授权失败 {r.status} {r.text[:180]}"
                return out
            cr = ctx.call("GET", f"/api/v1/channel/products?channelCode=WEB&appId={target_app}",
                          identity=identity)
            # 该端点返回裸 JSON 数组（Resp.json 会包成 {"_raw": [...]}），三种形态都兼容
            try:
                parsed = json.loads(cr.text)
            except Exception:  # noqa: BLE001
                parsed = cr.json()
            if isinstance(parsed, list):
                items = parsed
            elif isinstance(parsed, dict) and "_raw" in parsed:
                items = parsed.get("_raw") or []
            elif isinstance(parsed, dict):
                items = parsed.get("items") or []
            else:
                items = []
            out["channel_visible"] = any(
                isinstance(it, dict) and it.get("productId") == pid for it in (items or []))
            out["channel_http"] = cr.status
            out["channel_items"] = [it.get("productId") for it in items if isinstance(it, dict)]

        out["ok"] = True
        return out
    except Exception as e:  # noqa: BLE001
        out["error"] = f"build_published_product 异常: {e!r}"
        return out


def wait_tcp_ready(ctx: Any, host: str, port: int, timeout: int = 90) -> bool:
    return ctx.docker.wait_tcp(host, port, timeout=timeout)


def sleep(seconds: float) -> None:
    time.sleep(seconds)


def run_case(rec: Any, case_id: str, fn: Callable[[Any], None]) -> Any:
    """执行单个用例函数并兜底异常：未捕获异常记为 FAIL 且保留 traceback 证据。"""
    cr = rec.case(case_id)
    try:
        fn(cr)
    except Exception as e:  # noqa: BLE001
        cr.check("场景执行未抛出未捕获异常", False, traceback.format_exc(limit=4))
        cr.finish(FAIL, f"场景异常: {e!r}")
    return cr
