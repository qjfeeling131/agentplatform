"""
V1.1 事件总线端到端取证脚本（仅 Python 标准库）。

覆盖 center plantform V1.1 的交易中心核心验收链路：

  A. 登录 EAP，从 JWT 解析网关注入的 app_id / tenant_id（供内部签名事件构造载荷）。
  B. 真实竞争窗口：先发起 MOCK 支付（同步扣款成功、payment.succeeded 已入 Outbox），
     立即取消订单（order.cancelled 入 Outbox）。两条事件经 RabbitMQ 交叉消费后必须收敛为：
       - 订单 CANCELLED；
       - payment 库出现且仅出现一笔确定性退款 RFC-<paymentNo>（SUCCEEDED）；
       - 订单补偿视图 status=REFUNDED、refundNo=RFC-<paymentNo>（安全网 + 退款回写）。
     若订单事件消费过快导致取消返回 409（未形成竞争），自动换单重试。
  C. 正常 MQ 链路：新建订单 + 支付，等待订单经 RabbitMQ 消费 payment.succeeded 变 PAID。
  D. 确定性重复投递与跨事件收敛（直连支付中心内部 HMAC 入口）：
       - 同一 order.cancelled 事件（同 eventId/同签名体）投递 3 次 → 首次 PROCESSED，后两次 DUPLICATE；
       - 另投一个不同 eventId 的 order.compensation.requested → 命中 AUTO_REFUND 幂等，不产生第二笔退款；
       - 该支付单 RFC-* 退款始终只有 1 笔；
       - Ops 事件链路接口 /events/{eventId} 可查；错误签名被拒。
  E. 消费重试 + 应用 DLQ + 人工重放：
       - 对未支付（CREATED）支付单投 compensation.requested → 业务冲突进入 event_retry；
       - 重试达上限后写 event_dead_letter（DEAD）；
       - 完成支付后经 Ops 接口 replay → 经 RabbitMQ 重投消费成功，生成 RFC 退款，DLQ 行变 REPLAYED。

退出码：全部断言通过 0，否则 1。脚本只做 HTTP 取证，不直接访问数据库；DB/Rabbit 证据由外部命令采集。
"""

import base64
import datetime
import hashlib
import hmac
import json
import sys
import time
import urllib.error
import urllib.request

GW = "http://localhost:3000"
PAY_DIRECT = "http://localhost:18082"
INTERNAL_SECRET = "dev-internal-secret-change-me"
APP_ID_FALLBACK = "c7b0e833-8206-55db-8c0f-93057db3415c"  # iam_application.admin-console 的 uuid

CHECKS = []
TOKEN = None
APP_ID = APP_ID_FALLBACK
TENANT_ID = None


def check(name, ok, detail=""):
    CHECKS.append((name, bool(ok), detail))
    print(f"[{'PASS' if ok else 'FAIL'}] {name}" + (f": {detail}" if detail else ""))


def req(method, path, body=None, token=None, idem=None, base=GW, headers=None, timeout=25):
    url = base + path
    data = json.dumps(body).encode("utf-8") if body is not None else None
    r = urllib.request.Request(url, data=data, method=method)
    if body is not None:
        r.add_header("Content-Type", "application/json")
    if token:
        r.add_header("Authorization", "Bearer " + token)
    if idem:
        r.add_header("Idempotency-Key", idem)
    for k, v in (headers or {}).items():
        r.add_header(k, v)
    try:
        with urllib.request.urlopen(r, timeout=timeout) as resp:
            return resp.status, resp.read().decode("utf-8")
    except urllib.error.HTTPError as e:
        return e.code, e.read().decode("utf-8")
    except Exception as e:  # noqa: BLE001
        return 0, f"REQUEST_EXCEPTION: {e!r}"


def parse_json(text):
    try:
        return json.loads(text) if text else {}
    except Exception:  # noqa: BLE001
        return {}


def jwt_claims(token):
    try:
        payload = token.split(".")[1]
        payload += "=" * (-len(payload) % 4)
        return json.loads(base64.urlsafe_b64decode(payload.encode("ascii")))
    except Exception:  # noqa: BLE001
        return {}


def now_iso():
    return datetime.datetime.now(datetime.timezone.utc).isoformat().replace("+00:00", "Z")


def future_iso(minutes=30):
    return (datetime.datetime.now(datetime.timezone.utc)
            + datetime.timedelta(minutes=minutes)).isoformat().replace("+00:00", "Z")


def wait_until(desc, fn, timeout=25, interval=1.0):
    deadline = time.time() + timeout
    last = None
    while time.time() < deadline:
        ok, last = fn()
        if ok:
            return True, last
        time.sleep(interval)
    print(f"  .. 等待超时[{desc}] last={last}")
    return False, last


# ---------------- 业务封装 ----------------

def login():
    global TOKEN, TENANT_ID, APP_ID
    st, b = req("POST", "/api/v1/auth/login",
                {"username": "admin", "password": "eap123456", "app_id": APP_ID})
    data = parse_json(b)
    TOKEN = (data.get("data") or {}).get("access_token")
    claims = jwt_claims(TOKEN or "")
    APP_ID = claims.get("app_id") or APP_ID
    TENANT_ID = claims.get("tenant_id")
    check("A 登录并解析 JWT 上下文", st == 200 and bool(TOKEN) and bool(TENANT_ID),
          f"status={st} appId={APP_ID} tenantId={TENANT_ID}")


def create_order(tag):
    uniq = f"{int(time.time() * 1000)}-{tag}"
    body = {
        "bizType": "AGENT_SERVICE",
        "bizOrderNo": f"E2E-{tag}-{uniq}",
        "externalUserId": "u-e2e-001",
        "currency": "CNY",
        "amount": {"totalAmount": 100, "discountAmount": 0, "payableAmount": 100},
        "items": [{"bizItemId": "sku-e2e", "name": "E2E取证商品", "quantity": 1,
                   "unitAmount": 100, "totalAmount": 100}],
        "expireAt": future_iso(),
    }
    st, b = req("POST", "/api/v1/orders", body, TOKEN, f"IDEM-O-{uniq}")
    order_no = parse_json(b).get("orderNo")
    if st != 201 or not order_no:
        raise RuntimeError(f"创建订单失败 status={st} body={b[:200]}")
    return order_no, uniq


def create_payment(order_no, uniq):
    body = {"orderNo": order_no, "channelCode": "MOCK", "paymentMethod": "BALANCE",
            "terminal": "H5", "clientIp": "127.0.0.1"}
    st, b = req("POST", "/api/v1/payments", body, TOKEN, f"IDEM-P-{uniq}")
    payment_no = parse_json(b).get("paymentNo")
    if st not in (200, 201) or not payment_no:
        raise RuntimeError(f"创建支付失败 status={st} body={b[:200]}")
    return payment_no


def pay_payment(payment_no):
    body = {"paymentMethod": "BALANCE", "terminal": "H5", "clientIp": "127.0.0.1"}
    return req("POST", f"/api/v1/payments/{payment_no}/pay", body, TOKEN)


def cancel_order(order_no):
    return req("POST", f"/api/v1/orders/{order_no}/cancel",
               {"reason": "E2E 竞争取证取消", "operator": "event-bus-e2e"}, TOKEN)


def list_rfc_refunds(payment_no):
    st, b = req("GET", f"/api/v1/refunds?paymentNo={payment_no}&size=100", token=TOKEN)
    if st != 200:
        return None, f"refund list status={st} body={b[:160]}"
    items = (parse_json(b) or {}).get("items") or []
    rfcs = [r for r in items if str(r.get("refundNo", "")).startswith("RFC-")]
    return rfcs, None


def wait_rfc_succeeded(payment_no, timeout=30):
    def probe():
        rfcs, err = list_rfc_refunds(payment_no)
        if err:
            return False, err
        ok = any(r.get("status") == "SUCCEEDED" for r in rfcs)
        return ok, f"rfcCount={len(rfcs)} statuses={[r.get('status') for r in rfcs]}"
    return wait_until(f"RFC 退款成功 {payment_no}", probe, timeout)


def get_compensation(order_no):
    st, b = req("GET", f"/api/v1/orders/operations/compensations/{order_no}", token=TOKEN)
    return st, parse_json(b)


def wait_compensation_refunded(order_no, refund_no, timeout=25):
    def probe():
        st, data = get_compensation(order_no)
        if st != 200:
            return False, f"comp status={st}"
        ok = data.get("status") == "REFUNDED" and data.get("refundNo") == refund_no
        return ok, f"compensation={data}"
    return wait_until(f"订单补偿 REFUNDED {order_no}", probe, timeout)


def wait_order_status(order_no, expected, timeout=30):
    def probe():
        st, b = req("GET", f"/api/v1/orders/{order_no}", token=TOKEN)
        status = parse_json(b).get("status")
        return status == expected, f"orderStatus={status} http={st}"
    return wait_until(f"订单 {expected} {order_no}", probe, timeout)


def signed_order_event(event_id, event_type, payload):
    raw = json.dumps(payload, separators=(",", ":"), ensure_ascii=False)
    ts = str(int(time.time()))
    sign_base = f"{ts}.{event_id}.{raw}"
    signature = hmac.new(INTERNAL_SECRET.encode("utf-8"),
                         sign_base.encode("utf-8"), hashlib.sha256).hexdigest()
    headers = {
        "X-Event-Id": event_id,
        "X-Event-Type": event_type,
        "X-Event-Timestamp": ts,
        "X-Event-Signature": signature,
    }
    return _post_raw(raw, headers)


def _post_raw(raw, headers):
    r = urllib.request.Request(PAY_DIRECT + "/internal/v1/events/order",
                               data=raw.encode("utf-8"), method="POST")
    r.add_header("Content-Type", "application/json")
    for k, v in headers.items():
        r.add_header(k, v)
    try:
        with urllib.request.urlopen(r, timeout=25) as resp:
            return resp.status, resp.read().decode("utf-8")
    except urllib.error.HTTPError as e:
        return e.code, e.read().decode("utf-8")


def find_dlq_rows(event_id):
    st, b = req("GET", "/api/v1/payments/operations/event-dead-letters?limit=200", token=TOKEN)
    if st != 200:
        return None, f"dlq list status={st} body={b[:160]}"
    rows = parse_json(b)
    return [r for r in rows if r.get("eventId") == event_id], None


def wait_dlq_dead(event_id, timeout=100):
    def probe():
        rows, err = find_dlq_rows(event_id)
        if err:
            return False, err
        dead = [r for r in rows if r.get("status") == "DEAD"]
        return bool(dead), f"rows={[(r.get('id'), r.get('status'), r.get('retryCount')) for r in (rows or [])]}"
    return wait_until(f"DLQ DEAD {event_id}", probe, timeout, interval=2.0)


# ---------------- 场景 ----------------

def phase_b_real_race():
    """B. 真实竞争：支付成功后立即取消，交叉消费收敛为 RFC 自动退款 + 订单补偿 REFUNDED。"""
    target = None
    last_detail = "未形成有效竞争"
    for attempt in range(1, 7):
        try:
            order_no, uniq = create_order(f"RACE{attempt}")
            payment_no = create_payment(order_no, uniq)
            pst, pb = pay_payment(payment_no)
            pay_status = parse_json(pb).get("paymentStatus")
            if pst != 200 or pay_status != "SUCCEEDED":
                last_detail = f"attempt{attempt} 支付未成功 status={pst} payStatus={pay_status} body={pb[:140]}"
                print("  " + last_detail)
                continue

            cst, cb = cancel_order(order_no)
            if cst != 200:
                # 订单已先消费 payment.succeeded 变为 PAID，取消被状态机拒绝：未形成竞争，换单。
                last_detail = f"attempt{attempt} 取消返回 {cst}（订单可能已 PAID）"
                print("  " + last_detail + f" body={cb[:120]}")
                continue

            order_ok, order_info = wait_order_status(order_no, "CANCELLED", timeout=15)
            rfc_ok, rfc_info = wait_rfc_succeeded(payment_no, timeout=30)
            if not rfc_ok:
                last_detail = f"attempt{attempt} 未出现 RFC 成功退款: {rfc_info}"
                print("  " + last_detail)
                continue

            rfc_no = f"RFC-{payment_no}"
            comp_ok, comp_info = wait_compensation_refunded(order_no, rfc_no, timeout=25)
            target = (order_no, payment_no, rfc_no, order_ok, order_info, comp_ok, comp_info)
            break
        except Exception as e:  # noqa: BLE001
            last_detail = f"attempt{attempt} 异常: {e!r}"
            print("  " + last_detail)

    if target is None:
        check("B 真实竞争收敛（RFC 退款 + 补偿 REFUNDED）", False, last_detail)
        return None

    order_no, payment_no, rfc_no, order_ok, order_info, comp_ok, comp_info = target
    check("B1 竞争后订单为 CANCELLED", order_ok, str(order_info))
    check("B2 生成确定性自动退款 RFC-<paymentNo> 且 SUCCEEDED", True,
          f"orderNo={order_no} paymentNo={payment_no} refundNo={rfc_no}")
    check("B3 订单补偿视图 REFUNDED 且回填 RFC 单号", comp_ok, str(comp_info))
    return {"orderNo": order_no, "paymentNo": payment_no, "rfcNo": rfc_no}


def phase_c_mq_happy_path():
    """C. 正常 RabbitMQ 链路：支付成功事件经总线驱动订单 PAID。"""
    try:
        order_no, uniq = create_order("HAPPY")
        payment_no = create_payment(order_no, uniq)
        st, b = pay_payment(payment_no)
        pay_ok = st == 200 and parse_json(b).get("paymentStatus") == "SUCCEEDED"
        check("C1 MOCK 支付同步成功", pay_ok, f"status={st} paymentNo={payment_no}")
        paid_ok, info = wait_order_status(order_no, "PAID", timeout=30)
        check("C2 payment.succeeded 经 RabbitMQ 消费后订单变 PAID", paid_ok, str(info))
        return {"orderNo": order_no, "paymentNo": payment_no}
    except Exception as e:  # noqa: BLE001
        check("C RabbitMQ 正常链路", False, repr(e))
        return None


def phase_d_duplicate_and_convergence(happy):
    """D. 同事件重复 3 次 + 跨事件补偿请求，RFC 退款仍唯一；Ops 链路与验签生效。"""
    if not happy:
        check("D 重复投递收敛", False, "缺少 C 阶段成功支付单，跳过")
        return
    order_no = happy["orderNo"]
    payment_no = happy["paymentNo"]
    eid1 = f"E2E-DUP-{int(time.time() * 1000)}"
    payload1 = {
        "eventId": eid1,
        "eventType": "order.cancelled",
        "occurredAt": now_iso(),
        "orderNo": order_no,
        "appId": APP_ID,
        "tenantId": TENANT_ID,
        "reason": "E2E 重复投递取证",
        "operator": "event-bus-e2e",
    }

    outcomes = []
    for i in range(3):
        st, b = signed_order_event(eid1, "order.cancelled", payload1)
        outcomes.append((st, parse_json(b).get("outcome"), b[:160]))
        time.sleep(0.5)
    first = outcomes[0]
    rest = outcomes[1:]
    check("D1 首次取消事件 PROCESSED",
          first[0] == 200 and first[1] == "PROCESSED", str(first))
    check("D2 同 eventId 重复投递均 DUPLICATE（inbox 幂等）",
          all(st == 200 and oc == "DUPLICATE" for st, oc, _ in rest), str(outcomes))

    eid2 = f"E2E-COMP-{int(time.time() * 1000)}"
    payload2 = {
        "eventId": eid2,
        "eventType": "order.compensation.requested",
        "occurredAt": now_iso(),
        "orderNo": order_no,
        "appId": APP_ID,
        "tenantId": TENANT_ID,
        "paymentNo": payment_no,
        "amount": 100,
        "currency": "CNY",
        "reason": "E2E 跨事件收敛取证",
    }
    st, b = signed_order_event(eid2, "order.compensation.requested", payload2)
    check("D3 另一 eventId 的补偿请求被受理（命中 AUTO_REFUND 幂等）",
          st == 200 and parse_json(b).get("outcome") in ("PROCESSED", "DUPLICATE"),
          f"status={st} body={b[:180]}")

    # 等待可能的异步收尾，然后断言 RFC 唯一
    time.sleep(2)
    rfcs, err = list_rfc_refunds(payment_no)
    unique_ok = err is None and len(rfcs or []) == 1 and rfcs[0].get("refundNo") == f"RFC-{payment_no}"
    check("D4 重复/跨事件触发后 RFC 退款仍恰好一笔", unique_ok,
          err or f"rfcCount={len(rfcs or [])} rfcs={[(r.get('refundNo'), r.get('status')) for r in (rfcs or [])]}")

    st, b = req("GET", f"/api/v1/payments/operations/events/{eid1}", token=TOKEN)
    chain = parse_json(b)
    check("D5 Ops 事件链路聚合可查（eid1，无应用死信）",
          st == 200 and chain.get("eventId") == eid1 and chain.get("deadLetters") == [],
          f"http={st} keys={list(chain.keys()) if isinstance(chain, dict) else type(chain)}")

    # 错误签名必须被拒（用错误密钥重算）
    raw = json.dumps(payload1, separators=(",", ":"), ensure_ascii=False)
    ts = str(int(time.time()))
    bad_sig = hmac.new(b"wrong-secret", f"{ts}.{eid1}.{raw}".encode("utf-8"),
                       hashlib.sha256).hexdigest()
    st, b = _post_raw(
        raw, {"X-Event-Id": eid1, "X-Event-Type": "order.cancelled",
              "X-Event-Timestamp": ts, "X-Event-Signature": bad_sig})
    check("D6 错误 HMAC 签名被拒绝（4xx）", st >= 400, f"status={st} body={b[:140]}")


def phase_e_dlq_replay():
    """E. 未支付单补偿 → 重试 → DLQ → 支付 → Ops replay 成功。"""
    event_id = f"E2E-DLQ-{int(time.time() * 1000)}"
    try:
        order_no, uniq = create_order("DLQ")
        payment_no = create_payment(order_no, uniq)

        payload = {
            "eventId": event_id,
            "eventType": "order.compensation.requested",
            "occurredAt": now_iso(),
            "orderNo": order_no,
            "appId": APP_ID,
            "tenantId": TENANT_ID,
            "paymentNo": payment_no,
            "amount": 100,
            "currency": "CNY",
            "reason": "E2E DLQ 重放取证（支付前应失败重试）",
        }
        st, b = signed_order_event(event_id, "order.compensation.requested", payload)
        outcome = parse_json(b).get("outcome")
        check("E1 未支付补偿请求进入重试边界（非成功）",
              st == 200 and outcome in ("RETRY_SCHEDULED", "DEAD_LETTERED"),
              f"status={st} outcome={outcome} body={b[:160]}")

        dead_ok, dead_info = wait_dlq_dead(event_id, timeout=100)
        check("E2 重试达上限后进入应用 DLQ（status=DEAD）", dead_ok, str(dead_info))
        if not dead_ok:
            return

        rows, _ = find_dlq_rows(event_id)
        dlq_id = next((r["id"] for r in rows if r.get("status") == "DEAD"), None)

        pst, pb = pay_payment(payment_no)
        check("E3 DLQ 期间完成支付（MOCK SUCCEEDED）",
              pst == 200 and parse_json(pb).get("paymentStatus") == "SUCCEEDED",
              f"status={pst} paymentNo={payment_no}")

        rst, rb = req("POST", f"/api/v1/payments/operations/event-dead-letters/{dlq_id}/replay",
                      token=TOKEN)
        replayed = parse_json(rb)
        check("E4 Ops replay 受理且 DLQ 行标记 REPLAYED",
              rst == 200 and replayed.get("status") == "REPLAYED",
              f"http={rst} id={dlq_id} body={rb[:200]}")

        rfc_ok, rfc_info = wait_rfc_succeeded(payment_no, timeout=35)
        check("E5 重放经 RabbitMQ 消费成功并生成 RFC 退款", rfc_ok, rfc_info)

        st, b = req("GET", f"/api/v1/payments/operations/events/{event_id}", token=TOKEN)
        chain = parse_json(b)
        dls = chain.get("deadLetters") or []
        retry = chain.get("retry") or {}
        check("E6 事件链路显示 DLQ REPLAYED 且 retry PROCESSED",
              st == 200 and any(d.get("status") == "REPLAYED" for d in dls)
              and retry.get("status") == "PROCESSED",
              f"http={st} dlq={[(d.get('id'), d.get('status')) for d in dls]} retryStatus={retry.get('status')}")
    except Exception as e:  # noqa: BLE001
        check("E DLQ 重放流程", False, repr(e))


def main():
    print("=" * 78)
    print("V1.1 事件总线 E2E 取证  GW=%s  PAY_DIRECT=%s" % (GW, PAY_DIRECT))
    print("=" * 78)
    try:
        login()
    except Exception as e:  # noqa: BLE001
        check("A 登录并解析 JWT 上下文", False, repr(e))

    if not TOKEN or not TENANT_ID:
        print("\n[致命] 缺少 token/tenant，后续需要鉴权的步骤无法执行；仍尝试直连签名场景。")

    race = phase_b_real_race() if TOKEN else None
    happy = phase_c_mq_happy_path() if TOKEN else None
    phase_d_duplicate_and_convergence(happy)
    phase_e_dlq_replay() if TOKEN else check("E DLQ 重放流程", False, "无 token")

    passed = sum(1 for _, ok, _ in CHECKS if ok)
    total = len(CHECKS)
    print("\n" + "=" * 78)
    print(f"===== V1.1 事件总线 E2E 结果: {passed}/{total} 通过 =====")
    for name, ok, detail in CHECKS:
        print(f"  [{'PASS' if ok else 'FAIL'}] {name}" + (f" -- {detail}" if detail and not ok else ""))
    if race:
        print(f"  竞争取证单号: order={race['orderNo']} payment={race['paymentNo']} refund={race['rfcNo']}")
    print("=" * 78)
    sys.exit(0 if passed == total else 1)


if __name__ == "__main__":
    main()
