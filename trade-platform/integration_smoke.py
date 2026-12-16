"""
EAP 平台（Python 基础服务）与公共交易服务（Java 订单中心/支付中心）端到端联调脚本。

链路：登录 EAP 拿 token → 经网关创建订单 → 创建支付（MOCK 渠道）→ 发起支付（同步成功）
      → outbox 事件推送到订单中心 → 订单状态变 PAID → 部分退款 → 验证退款到账。

验证点：
  1. 网关对交易接口的未认证拦截（无 token → 401）
  2. 网关解析 EAP JWT 注入 X-App-Id / X-Tenant-Id（Java 服务只信任网关注入）
  3. 支付中心 → 订单中心金额核验（HttpOrderCenterClient）
  4. 支付中心 → 订单中心事件推送（HMAC 签名，OrderCenterEventForwarder）
  5. 订单状态机：CREATED → PAID → 部分退款
"""
import json
import urllib.request
import urllib.error
import datetime
import time
import sys

GW = "http://localhost:3000"
ORDER_DIRECT = "http://localhost:18081"
APP_ID = "c7b0e833-8206-55db-8c0f-93057db3415c"  # iam_application.admin-console 的 uuid

results = []


def step(name, fn):
    try:
        ok, detail = fn()
    except Exception as exc:  # noqa: BLE001
        ok, detail = False, f"EXCEPTION: {exc}"
    results.append((name, ok, detail))
    tag = "PASS" if ok else "FAIL"
    print(f"[{tag}] {name}: {detail}")
    return ok


def doc_of(fn):
    doc = fn.__doc__
    if not doc:
        return fn.__name__
    return doc.strip().splitlines()[0]


def req(method, path, body=None, token=None, idem=None, base=GW, timeout=20, headers=None):
    url = base + path
    data = json.dumps(body).encode("utf-8") if body is not None else None
    r = urllib.request.Request(url, data=data, method=method)
    if body is not None:
        r.add_header("Content-Type", "application/json")
    if token:
        r.add_header("Authorization", "Bearer " + token)
    if idem:
        r.add_header("Idempotency-Key", idem)
    for key, value in (headers or {}).items():
        r.add_header(key, value)
    try:
        with urllib.request.urlopen(r, timeout=timeout) as resp:
            return resp.status, resp.read().decode("utf-8")
    except urllib.error.HTTPError as e:
        return e.code, e.read().decode("utf-8")


token = None
order_no = None
payment_no = None
uniq = str(int(time.time()))
# 幂等重放必须与首次请求逐字节一致（含 expireAt），故全局只算一次
ORDER_EXPIRE = (datetime.datetime.now(datetime.timezone.utc) + datetime.timedelta(minutes=30)).isoformat().replace("+00:00", "Z")


def s01_gateway_blocks_unauthenticated():
    """无 token 访问交易接口应被网关拦截（401）。"""
    st, _ = req("POST", "/api/v1/orders", {"bizType": "smoke"})
    return st == 401, f"status={st} (expected 401)"


def s02_login():
    """登录 EAP 获取访问令牌（携带 app_id，使 token 含应用上下文）。"""
    global token
    st, b = req("POST", "/api/v1/auth/login",
                {"username": "admin", "password": "eap123456", "app_id": APP_ID})
    data = json.loads(b)
    token = (data.get("data") or {}).get("access_token")
    return st == 200 and bool(token), f"status={st} token_len={len(token or '')}"


def s03_direct_order_without_context_rejected():
    """直连订单中心、不带 X-App-Id/X-Tenant-Id 应被拒绝（只信任网关注入）。"""
    body = {
        "bizType": "SMOKE", "bizOrderNo": "DIRECT-REJECT-" + uniq,
        "currency": "CNY",
        "amount": {"totalAmount": 100, "discountAmount": 0, "payableAmount": 100},
        "items": [{"bizItemId": "x", "name": "x", "quantity": 1, "unitAmount": 100, "totalAmount": 100}],
        "expireAt": (datetime.datetime.now(datetime.timezone.utc) + datetime.timedelta(minutes=30)).isoformat().replace("+00:00", "Z"),
    }
    st, _ = req("POST", "/api/v1/orders", body, idem="DIRECT-REJECT-" + uniq, base=ORDER_DIRECT)
    return st in (400, 401), f"status={st} (expected 400/401, context missing)"


def s03b_direct_order_with_forged_context_rejected():
    """直连订单中心、伪造 X-App-Id/X-Tenant-Id 但无签名应被拒绝（401）。"""
    body = {
        "bizType": "SMOKE", "bizOrderNo": "DIRECT-FORGED-" + uniq,
        "currency": "CNY",
        "amount": {"totalAmount": 100, "discountAmount": 0, "payableAmount": 100},
        "items": [{"bizItemId": "x", "name": "x", "quantity": 1, "unitAmount": 100, "totalAmount": 100}],
        "expireAt": ORDER_EXPIRE,
    }
    st, _ = req("POST", "/api/v1/orders", body, idem="DIRECT-FORGED-" + uniq, base=ORDER_DIRECT,
                headers={"X-App-Id": "forged-app", "X-Tenant-Id": "forged-tenant"})
    return st == 401, f"status={st} (expected 401, signature missing)"


def s04_create_order_via_gateway():
    global order_no
    body = {
        "bizType": "AGENT_SERVICE",
        "bizOrderNo": "SMOKE-" + uniq,
        "externalUserId": "u-smoke-001",
        "currency": "CNY",
        "amount": {"totalAmount": 119800, "discountAmount": 0, "payableAmount": 119800},
        "items": [{"bizItemId": "sku-pro-001", "name": "智能体专业版", "quantity": 1,
                   "unitAmount": 119800, "totalAmount": 119800}],
        "expireAt": ORDER_EXPIRE,
    }
    st, b = req("POST", "/api/v1/orders", body, token, "IDEM-ORDER-" + uniq)
    data = json.loads(b) if b else {}
    order_no = data.get("orderNo")
    return st == 201 and bool(order_no), f"status={st} orderNo={order_no} status_field={data.get('status')}"


def s05_create_payment():
    global payment_no
    body = {"orderNo": order_no, "channelCode": "MOCK", "paymentMethod": "BALANCE",
            "terminal": "H5", "clientIp": "127.0.0.1"}
    st, b = req("POST", "/api/v1/payments", body, token, "IDEM-PAY-" + uniq)
    data = json.loads(b) if b else {}
    payment_no = data.get("paymentNo")
    return st in (200, 201) and bool(payment_no), f"status={st} paymentNo={payment_no}"


def s06_pay_with_mock_channel():
    """MOCK 渠道 pay 同步返回 SUCCEEDED。"""
    body = {"paymentMethod": "BALANCE", "terminal": "H5", "clientIp": "127.0.0.1"}
    st, b = req("POST", f"/api/v1/payments/{payment_no}/pay", body, token)
    data = json.loads(b) if b else {}
    return st == 200 and data.get("paymentStatus") == "SUCCEEDED", f"status={st} payStatus={data.get('paymentStatus')}"


def s07_order_becomes_paid():
    """支付成功事件经 outbox relay 推送到订单中心，订单状态变为 PAID。"""
    last = None
    for i in range(20):
        st, b = req("GET", f"/api/v1/orders/{order_no}", token=token)
        data = json.loads(b) if b else {}
        last = data.get("status")
        if last == "PAID":
            amt = data.get("amount") or {}
            return True, f"status=PAID after {i}s paidAmount={amt.get('paidAmount')}"
        time.sleep(1)
    return False, f"order still {last} after 20s"


def s08_partial_refund():
    body = {"paymentNo": payment_no, "refundAmount": 5000, "reason": "联调测试部分退款"}
    st, b = req("POST", "/api/v1/refunds", body, token, "IDEM-REFUND-" + uniq)
    return st in (200, 201), f"status={st} body={b[:160]}"


def s09_refund_reflected_on_order():
    last = None
    for i in range(15):
        st, b = req("GET", f"/api/v1/orders/{order_no}", token=token)
        data = json.loads(b) if b else {}
        amt = data.get("amount") or {}
        last = amt.get("refundedAmount")
        if (last or 0) >= 5000:
            return True, (f"orderStatus={data.get('status')} "
                          f"refundedAmount={amt.get('refundedAmount')} "
                          f"refundableAmount={amt.get('refundableAmount')}")
        time.sleep(1)
    return False, f"refundedAmount still {last} after 15s"


def s10_idempotency_replay():
    """同一幂等键再次创建订单应返回同一订单（不重复创建）。"""
    body = {
        "bizType": "AGENT_SERVICE", "bizOrderNo": "SMOKE-" + uniq,
        "externalUserId": "u-smoke-001", "currency": "CNY",
        "amount": {"totalAmount": 119800, "discountAmount": 0, "payableAmount": 119800},
        "items": [{"bizItemId": "sku-pro-001", "name": "智能体专业版", "quantity": 1,
                   "unitAmount": 119800, "totalAmount": 119800}],
        "expireAt": ORDER_EXPIRE,
    }
    st, b = req("POST", "/api/v1/orders", body, token, "IDEM-ORDER-" + uniq)
    data = json.loads(b) if b else {}
    return st == 201 and data.get("orderNo") == order_no, f"status={st} sameOrderNo={data.get('orderNo') == order_no}"


STEPS = [
    s01_gateway_blocks_unauthenticated,
    s02_login,
    s03_direct_order_without_context_rejected,
    s03b_direct_order_with_forged_context_rejected,
    s04_create_order_via_gateway,
    s05_create_payment,
    s06_pay_with_mock_channel,
    s07_order_becomes_paid,
    s08_partial_refund,
    s09_refund_reflected_on_order,
    s10_idempotency_replay,
]

if __name__ == "__main__":
    print(f"网关: {GW}  订单中心直连: {ORDER_DIRECT}\n")
    for s in STEPS:
        if not step(doc_of(s), s):
            # 关键步骤失败则后续无意义，但仍尽量跑完可读步骤
            if s in (s02_login, s04_create_order_via_gateway, s05_create_payment):
                print("\n[关键步骤失败，终止后续依赖步骤]")
                break
    passed = sum(1 for _, ok, _ in results if ok)
    print(f"\n===== 联调结果: {passed}/{len(results)} 通过 =====")
    for name, ok, detail in results:
        print(f"  [{'PASS' if ok else 'FAIL'}] {name}")
    sys.exit(0 if passed == len(results) else 1)
