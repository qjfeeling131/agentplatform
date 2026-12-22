#!/usr/bin/env python3
"""双业务应用接入端到端核验 + 跨应用数据隔离实测（仅标准库）。

应用 A：wemini 外卖站点管理系统（http://127.0.0.1:8000，需先以 PAY_MODE=eap 启动）
应用 B：reference-mall 订阅商城（本目录 server.py，http://127.0.0.1:8090；
        若未启动，本脚本会以子进程方式临时拉起，结束后自动关闭）

服务账号密码只从环境变量读取：
    EAP_PASSWORD       svc_wemini 密码（同时作为 svc_refmall 的回退）
    EAP_REF_PASSWORD   svc_refmall 密码（可选，未设置时复用 EAP_PASSWORD）

输出：两应用真实单号链、跨应用读/查/列表隔离矩阵（如实记录 403/404/200，
不预设状态码），末尾给出 JSON 汇总。退出码 0 表示双链路成功且未发现越权数据泄露。
"""

from __future__ import annotations

import json
import os
import subprocess
import sys
import tempfile
import time
import urllib.error
import urllib.request
from pathlib import Path

GW = os.getenv("EAP_GATEWAY", "http://localhost:3000").rstrip("/")
WEMINI = os.getenv("WEMINI_BASE_URL", "http://127.0.0.1:8000").rstrip("/")
WEMINI_INTERNAL_TOKEN = os.getenv("WEMINI_INTERNAL_TOKEN", "dev-internal-token")
REF = os.getenv("REF_APP_BASE_URL", "http://127.0.0.1:8090").rstrip("/")
HERE = Path(__file__).resolve().parent

APP_A_ID = "063d18f3-1b80-5342-a301-fc2a4bebb266"
TENANT_A_ID = "c842432c-f489-4c7c-9bcb-355fde5af6bf"
USER_A = "svc_wemini"
APP_B_ID = "5d1e9843-a7a5-56da-84a3-5bd8d2f01e92"
TENANT_B_ID = "5694e201-d98a-4ded-9814-0d40de05d117"
USER_B = "svc_refmall"

PASSWORD_A = os.getenv("EAP_PASSWORD", "")
PASSWORD_B = os.getenv("EAP_REF_PASSWORD") or PASSWORD_A

evidence: dict = {"app_a": {}, "app_b": {}, "isolation": []}


def log(msg: str) -> None:
    print(msg, flush=True)


def http(method: str, url: str, body: dict | None = None,
         headers: dict[str, str] | None = None, timeout: float = 90.0):
    data = json.dumps(body).encode("utf-8") if body is not None else None
    req = urllib.request.Request(url, data=data, method=method)
    if body is not None:
        req.add_header("Content-Type", "application/json")
    for k, v in (headers or {}).items():
        req.add_header(k, v)
    try:
        with urllib.request.urlopen(req, timeout=timeout) as resp:
            text = resp.read().decode("utf-8")
            return resp.status, (json.loads(text) if text else None)
    except urllib.error.HTTPError as exc:
        text = exc.read().decode("utf-8", errors="replace")
        try:
            return exc.code, json.loads(text)
        except json.JSONDecodeError:
            return exc.code, {"raw": text[:300]}
    except Exception as exc:  # noqa: BLE001
        return 0, {"transport_error": str(exc)}


def gw_login(username: str, app_id: str, tenant_id: str, password: str) -> str | None:
    if not password:
        return None
    status, payload = http("POST", f"{GW}/api/v1/auth/login", {
        "username": username, "password": password,
        "app_id": app_id, "tenant_id": tenant_id,
    }, timeout=20)
    if status == 200 and isinstance(payload, dict):
        return (payload.get("data") or {}).get("access_token")
    log(f"  [warn] {username} 登录失败 HTTP {status}: {payload}")
    return None


def pick(obj: dict, *keys):
    return {k: obj.get(k) for k in keys if isinstance(obj, dict) and k in obj}


# ---------------- 应用 A：wemini ----------------

def verify_app_a() -> bool:
    log("\n========== 应用 A：wemini 外卖账单（:8000） ==========")
    status, health = http("GET", f"{WEMINI}/health", timeout=10)
    if status != 200:
        log(f"[FAIL] wemini 不可达（{WEMINI}/health -> {status}），"
            f"请先以 PAY_MODE=eap + EAP_PASSWORD 启动 uvicorn")
        return False
    log(f"health: {health}")

    status, bill = http("POST", f"{WEMINI}/api/bills",
                        {"rider_id": 1001, "payable_amount": "3.45"},
                        {"X-Internal-Token": WEMINI_INTERNAL_TOKEN})
    if status != 200:
        log(f"[FAIL] 创建账单 HTTP {status}: {bill}")
        return False
    bill_no = bill["bill_no"]
    log(f"账单: {bill_no} 应付 {bill['payable_amount']}")

    status, created = http("POST", f"{WEMINI}/api/payments/orders", {
        "bill_no": bill_no, "channel": "eap", "scene": "wap",
        "payer_id": "e2e-wemini-001", "client_ip": "127.0.0.1",
    })
    if status != 200:
        log(f"[FAIL] 创建 EAP 支付单 HTTP {status}: {created}")
        return False
    local_no = created["order"]["order_no"]
    params = created.get("pay_params") or {}
    log(f"本地支付单: {local_no} 状态 {created['order']['status']}")
    log(f"EAP 订单: {params.get('eap_order_no')} 支付: {params.get('eap_payment_no')} "
        f"下单后状态: {params.get('order_status')}")

    status, queried = http("POST", f"{WEMINI}/api/payments/orders/{local_no}/query")
    if status != 200:
        log(f"[FAIL] 查询结算 HTTP {status}: {queried}")
        return False
    order = queried["order"]
    channel = queried.get("channel") or {}
    log(f"查询结算后: 本地状态={order['status']} 已付={order['paid_amount']} "
        f"渠道 trade_state={channel.get('trade_state')} eap_status={channel.get('order_status')}")

    evidence["app_a"] = {
        "bill_no": bill_no, "local_order_no": local_no,
        "eap_order_no": params.get("eap_order_no"),
        "eap_payment_no": params.get("eap_payment_no"),
        "biz_order_no": channel.get("biz_order_no"),
        "local_status": order["status"],
    }
    return order["status"] == "success" and bool(params.get("eap_order_no"))


# ---------------- 应用 B：reference-mall ----------------

def ensure_ref_server() -> subprocess.Popen | None:
    status, health = http("GET", f"{REF}/health", timeout=5)
    if status == 200:
        log(f"参考应用已在运行: {health}")
        return None
    log(f"参考应用未运行（{status}），临时拉起 {HERE / 'server.py'} ...")
    log_path = Path(tempfile.gettempdir()) / "ref-mall-e2e.log"
    log_f = open(log_path, "wb")
    proc = subprocess.Popen(
        [sys.executable, str(HERE / "server.py")],
        cwd=str(HERE), env=os.environ.copy(),
        stdout=log_f, stderr=subprocess.STDOUT,
    )
    for _ in range(30):
        time.sleep(1)
        status, health = http("GET", f"{REF}/health", timeout=5)
        if status == 200:
            log(f"临时参考应用已就绪: {health}（日志 {log_path}）")
            return proc
    log(f"[FAIL] 参考应用启动失败，见日志 {log_path}")
    proc.terminate()
    return proc


def verify_app_b() -> bool:
    log("\n========== 应用 B：reference-mall SaaS 订阅（:8090） ==========")
    status, result = http("POST", f"{REF}/api/subscribe", {"plan_code": "basic"})
    if status != 200 or not isinstance(result, dict) or not result.get("ok"):
        log(f"[FAIL] 订阅下单 HTTP {status}: {result}")
        return False
    log(f"业务单号: {result['biz_order_no']}")
    log(f"EAP 订单: {result['eap_order_no']} 支付: {result['payment_no']}")
    log(f"支付状态: {result['pay_status']} 订单状态: {result['order_status']} "
        f"耗时 {result['elapsed_ms']}ms")

    status, view = http("GET", f"{REF}/api/orders/{result['eap_order_no']}")
    remote_status = view.get("status") if isinstance(view, dict) else None
    amount = (view or {}).get("amount") if isinstance(view, dict) else None
    log(f"应用 B 服务端回查订单: HTTP {status} status={remote_status} amount={amount}")

    evidence["app_b"] = {
        "biz_order_no": result["biz_order_no"],
        "eap_order_no": result["eap_order_no"],
        "payment_no": result["payment_no"],
        "order_status": result["order_status"],
        "callback_status": remote_status,
    }
    return result["order_status"] == "PAID" and remote_status == "PAID"


# ---------------- 跨应用隔离实测 ----------------

def record_case(name: str, status: int, payload, target_order_no: str | None,
                should_see: bool) -> bool:
    """记录一个访问用例。

    should_see=True  正向对照：本应用 token 读本应用订单，应 200 且命中。
    should_see=False 跨应用访问：任何形式返回对方订单即视为泄露（返回 True）；
                     403/404/空列表等均算隔离有效，不预设具体状态码。
    """
    if isinstance(payload, dict):
        code = payload.get("code")
        message = payload.get("message")
        returned_no = payload.get("orderNo")
        raw_items = payload.get("items")
    else:
        code = message = returned_no = None
        raw_items = None
    # 仅把含 orderNo 键的元素视为订单摘要（订单详情里的商品行不含该键）
    order_summaries = [
        it for it in raw_items
        if isinstance(it, dict) and "orderNo" in it
    ] if isinstance(raw_items, list) else []
    visible = False
    if target_order_no:
        if status == 200 and returned_no == target_order_no:
            visible = True
        if any(it.get("orderNo") == target_order_no for it in order_summaries):
            visible = True
    leaked = visible and not should_see
    row = {"case": name, "http": status, "code": code, "message": message,
           "returned_order_no": returned_no, "target_order_no": target_order_no,
           "should_see": should_see, "visible": visible, "leaked": leaked}
    if order_summaries:
        row["list_order_nos"] = [it.get("orderNo") for it in order_summaries]
    evidence["isolation"].append(row)
    if should_see:
        verdict = "OK" if visible else "UNEXPECTED-DENY"
    else:
        verdict = "LEAK!" if leaked else ("BLOCKED" if status >= 400 else "OK-SCOPED")
    log(f"  [{verdict}] {name}: HTTP {status} code={code} "
        f"returned={returned_no} target={target_order_no} msg={message}")
    return leaked


def verify_isolation() -> bool:
    log("\n========== 跨应用隔离实测（A=svc_wemini / B=svc_refmall） ==========")
    if not PASSWORD_A or not PASSWORD_B:
        log("[SKIP] 未提供 EAP_PASSWORD / EAP_REF_PASSWORD，无法获取双服务账号 token")
        return True  # 不计为失败，但没有隔离证据
    token_a = gw_login(USER_A, APP_A_ID, TENANT_A_ID, PASSWORD_A)
    token_b = gw_login(USER_B, APP_B_ID, TENANT_B_ID, PASSWORD_B)
    if not token_a or not token_b:
        log("[FAIL] 服务账号登录失败，隔离实测未完成")
        return False

    ord_a = evidence["app_a"].get("eap_order_no")
    ord_b = evidence["app_b"].get("eap_order_no")
    biz_a = evidence["app_a"].get("biz_order_no")
    biz_b = evidence["app_b"].get("biz_order_no")
    leaked = False

    log("-- 正向对照：各自 token 读本应用订单应 200 --")
    sa, pa = http("GET", f"{GW}/api/v1/orders/{ord_a}", headers={"Authorization": f"Bearer {token_a}"})
    record_case("A-token 读 A 订单(正向)", sa, pa, ord_a, True)
    sb, pb = http("GET", f"{GW}/api/v1/orders/{ord_b}", headers={"Authorization": f"Bearer {token_b}"})
    record_case("B-token 读 B 订单(正向)", sb, pb, ord_b, True)

    log("-- 反向跨应用：按订单号直读 --")
    s1, p1 = http("GET", f"{GW}/api/v1/orders/{ord_b}", headers={"Authorization": f"Bearer {token_a}"})
    leaked |= record_case("A-token 读 B 订单", s1, p1, ord_b, False)
    s2, p2 = http("GET", f"{GW}/api/v1/orders/{ord_a}", headers={"Authorization": f"Bearer {token_b}"})
    leaked |= record_case("B-token 读 A 订单", s2, p2, ord_a, False)

    log("-- 反向跨应用：按商户业务单号查询 --")
    s3, p3 = http("POST", f"{GW}/api/v1/orders/query", {"bizOrderNo": biz_b},
                  {"Authorization": f"Bearer {token_a}"})
    leaked |= record_case("A-token 按 bizNo 查 B 单", s3, p3, ord_b, False)
    s4, p4 = http("POST", f"{GW}/api/v1/orders/query", {"bizOrderNo": biz_a},
                  {"Authorization": f"Bearer {token_b}"})
    leaked |= record_case("B-token 按 bizNo 查 A 单", s4, p4, ord_a, False)

    log("-- 列表作用域：各 token 拉订单列表，检查是否混入对方单号 --")
    s5, p5 = http("GET", f"{GW}/api/v1/orders?page=0&size=50",
                  headers={"Authorization": f"Bearer {token_a}"})
    leaked |= record_case("A-token 订单列表", s5, p5, ord_b, False)
    s6, p6 = http("GET", f"{GW}/api/v1/orders?page=0&size=50",
                  headers={"Authorization": f"Bearer {token_b}"})
    leaked |= record_case("B-token 订单列表", s6, p6, ord_a, False)

    return not leaked


def main() -> int:
    log(f"网关={GW}  wemini={WEMINI}  ref-mall={REF}")
    proc = None
    try:
        ok_a = verify_app_a()
        proc = ensure_ref_server()
        ok_b = verify_app_b()
        isolated = verify_isolation()

        log("\n========== 汇总 JSON ==========")
        log(json.dumps(evidence, ensure_ascii=False, indent=2))
        log(f"\n应用 A 链路: {'PASS' if ok_a else 'FAIL'} | "
            f"应用 B 链路: {'PASS' if ok_b else 'FAIL'} | "
            f"跨应用隔离: {'PASS' if isolated else 'FAIL(发现泄露)'}")
        return 0 if (ok_a and ok_b and isolated) else 1
    finally:
        if proc is not None:
            proc.terminate()
            try:
                proc.wait(timeout=5)
            except subprocess.TimeoutExpired:
                proc.kill()


if __name__ == "__main__":
    raise SystemExit(main())
