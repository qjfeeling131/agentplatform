#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""
交易中心双业务应用入驻脚本（仅用于本地 Docker 开发/验收环境）。

做且只做以下幂等操作（重复执行结果一致）：
  1. 用平台管理员账号经网关登录；
  2. 创建两个独立租户（wemini-site / ref-mall，已存在则复用）；
  3. 创建两个服务账号并以 business_user 加入各自租户；
  4. 在 agent_iam_db 写入/重置服务账号凭证（复制 admin 的 PBKDF2 哈希，
     因此本地密码与 admin 相同，均为 eap123456，可用 EAP_SVC_PASSWORD 覆盖）；
  5. 经 app-service 内部接口登记两个交易应用并绑定各自租户；
  6. 用两个服务账号分别登录自检，并直连 app-service 验证准入返回 204。

不修改任何平台代码、不重建容器、不删除数据。

用法：
  python onboard.py              # 执行入驻 + 自检，落盘 onboarding.json
  python onboard.py --check      # 只读取 onboarding.json 并重新登录/准入自检
  python onboard.py --print-env  # 打印两个应用可供业务后端使用的环境变量
"""
from __future__ import annotations

import argparse
import json
import os
import subprocess
import sys
import urllib.error
import urllib.request
import uuid
from pathlib import Path

GW = os.getenv("EAP_GATEWAY_URL", "http://localhost:3000").rstrip("/")
APP_SVC = os.getenv("EAP_APP_SERVICE_URL", "http://localhost:18084").rstrip("/")
INTERNAL_SECRET = os.getenv("TRADE_INTERNAL_SECRET", "dev-internal-secret-change-me")
PG_CONTAINER = os.getenv("EAP_PG_CONTAINER", "eap-postgres-1")
ADMIN_USERNAME = os.getenv("EAP_ADMIN_USERNAME", "admin")
ADMIN_PASSWORD = os.getenv("EAP_ADMIN_PASSWORD", "eap123456")
SVC_PASSWORD = os.getenv("EAP_SVC_PASSWORD", "eap123456")
CONSOLE_APP_ID = "c7b0e833-8206-55db-8c0f-93057db3415c"

STATE_PATH = Path(__file__).with_name("onboarding.json")

# 与平台 backend/eap_platform/tools.py stable_uuid("app", code) 同一算法，
# 与现有控制台应用 c7b0e833-... 的生成规则保持一致。
def app_uuid(code: str) -> str:
    return str(uuid.uuid5(uuid.NAMESPACE_URL, "eap:app:" + code))


APP_SPECS = [
    {
        "key": "wemini",
        "code": "wemini-site-admin",
        "app_id": app_uuid("wemini-site-admin"),
        "app_name": "外卖站点管理系统(wemini)",
        "app_type": "H5_MP",
        "contact": "wemini-local@business.local",
        "tenant_code": "wemini-site",
        "tenant_name": "外卖站点运营（wemini 接入）",
        "username": "svc_wemini",
        "display_name": "wemini 服务账号",
        "email": "svc_wemini@business.local",
    },
    {
        "key": "reference_mall",
        "code": "reference-mall",
        "app_id": app_uuid("reference-mall"),
        "app_name": "参考业务应用-订阅商城",
        "app_type": "H5",
        "contact": "reference-mall@business.local",
        "tenant_code": "ref-mall",
        "tenant_name": "参考业务（SaaS 订阅商城）",
        "username": "svc_refmall",
        "display_name": "参考商城服务账号",
        "email": "svc_refmall@business.local",
    },
]


# ----------------------------- HTTP 基础 -----------------------------

def http(method: str, url: str, body=None, token: str | None = None,
         headers: dict | None = None, timeout: int = 20):
    data = json.dumps(body, ensure_ascii=False).encode("utf-8") if body is not None else None
    req_headers = {"Content-Type": "application/json; charset=utf-8"} if body is not None else {}
    if token:
        req_headers["Authorization"] = "Bearer " + token
    if headers:
        req_headers.update(headers)
    req = urllib.request.Request(url, data=data, method=method, headers=req_headers)
    try:
        with urllib.request.urlopen(req, timeout=timeout) as resp:
            text = resp.read().decode("utf-8")
            return resp.status, (json.loads(text) if text else {})
    except urllib.error.HTTPError as exc:
        text = exc.read().decode("utf-8", "replace")
        try:
            parsed = json.loads(text)
        except json.JSONDecodeError:
            parsed = {"raw": text}
        return exc.code, parsed
    except urllib.error.URLError as exc:
        raise SystemExit(f"[FATAL] 无法连接 {url}: {exc}") from exc


def expect_ok(step: str, method: str, url: str, **kw):
    status, payload = http(method, url, **kw)
    if status >= 400:
        raise SystemExit(f"[FATAL] {step} 失败: {method} {url} -> {status} {payload}")
    return payload.get("data") if isinstance(payload, dict) else None


def login(username: str, password: str, app_id: str, tenant_id: str | None = None):
    body = {"username": username, "password": password, "app_id": app_id}
    if tenant_id:
        body["tenant_id"] = tenant_id
    status, payload = http("POST", f"{GW}/api/v1/auth/login", body)
    token = ((payload or {}).get("data") or {}).get("access_token") if isinstance(payload, dict) else None
    if status != 200 or not token:
        raise SystemExit(f"[FATAL] 登录失败 {username}: status={status} payload={payload}")
    data = payload["data"]
    return token, data


# ----------------------------- 入驻步骤 -----------------------------

def find_tenant(admin_token: str, code: str):
    data = expect_ok("查询租户列表", "GET",
                     f"{GW}/api/v1/tenants?page=1&page_size=100", token=admin_token)
    for item in (data or {}).get("items", []):
        if item.get("tenant_code") == code or item.get("code") == code:
            return item
    return None


def ensure_tenant(admin_token: str, spec: dict) -> str:
    existing = find_tenant(admin_token, spec["tenant_code"])
    if existing:
        tenant_id = existing.get("id") or existing.get("tenant_id")
        print(f"  - 租户已存在，复用: {spec['tenant_code']} -> {tenant_id}")
        return tenant_id
    data = expect_ok(
        "创建租户", "POST", f"{GW}/api/v1/tenants", token=admin_token,
        body={"tenant_code": spec["tenant_code"], "tenant_name": spec["tenant_name"],
              "isolation_mode": "SHARED", "isolation_level": "L1"})
    tenant_id = data["id"]
    print(f"  - 创建租户: {spec['tenant_code']} -> {tenant_id}")
    return tenant_id


def find_user(admin_token: str, username: str):
    data = expect_ok("查询用户", "GET",
                     f"{GW}/api/v1/users?page=1&page_size=100&keyword={username}",
                     token=admin_token)
    for item in (data or {}).get("items", []):
        if item.get("username") == username:
            return item
    return None


def ensure_user(admin_token: str, spec: dict) -> str:
    existing = find_user(admin_token, spec["username"])
    if existing:
        user_id = existing.get("id") or existing.get("user_id")
        print(f"  - 用户已存在，复用: {spec['username']} -> {user_id}")
        return user_id
    data = expect_ok(
        "创建服务账号", "POST", f"{GW}/api/v1/users", token=admin_token,
        body={"username": spec["username"], "display_name": spec["display_name"],
              "email": spec["email"], "language": "zh-CN", "timezone": "Asia/Shanghai"})
    user_id = data["id"]
    print(f"  - 创建服务账号: {spec['username']} -> {user_id}")
    return user_id


def ensure_member(admin_token: str, tenant_id: str, user_id: str, username: str):
    status, payload = http(
        "POST", f"{GW}/api/v1/tenants/{tenant_id}/members",
        token=admin_token, body={"user_id": user_id, "member_role": "business_user"})
    if status < 400:
        print(f"  - 已加入租户: {username} @ {tenant_id}")
        return
    message = json.dumps(payload, ensure_ascii=False)
    if status == 409 or "已" in message:
        print(f"  - 租户成员关系已存在，跳过: {username}")
        return
    raise SystemExit(f"[FATAL] 添加租户成员失败: {status} {payload}")


def provision_credential(username: str, user_id: str):
    """复制 admin 的密码哈希，保证本地服务账号密码为 SVC_PASSWORD（默认同 demo 密码）。"""
    sql = f"""
DO $$
DECLARE v_hash text;
BEGIN
  SELECT password_hash INTO v_hash FROM iam_credential WHERE username = 'admin';
  IF v_hash IS NULL THEN
    RAISE EXCEPTION '未找到 admin 凭证哈希，无法初始化 %', '{username}';
  END IF;
  IF EXISTS (SELECT 1 FROM iam_credential WHERE username = '{username}') THEN
    UPDATE iam_credential
       SET user_id = '{user_id}', password_hash = v_hash, status = 'ACTIVE',
           failed_attempts = 0, locked_until = NULL, updated_at = NOW()
     WHERE username = '{username}';
  ELSE
    INSERT INTO iam_credential (id, user_id, username, password_hash, status)
    VALUES (gen_random_uuid(), '{user_id}', '{username}', v_hash, 'ACTIVE');
  END IF;
END $$;
"""
    cmd = ["docker", "exec", "-i", PG_CONTAINER, "psql", "-U", "postgres",
           "-d", "agent_iam_db", "-v", "ON_ERROR_STOP=1", "-q"]
    result = subprocess.run(cmd, input=sql, text=True, capture_output=True, encoding="utf-8")
    if result.returncode != 0:
        raise SystemExit(
            f"[FATAL] 写入 iam_credential 失败（请确认容器 {PG_CONTAINER} 运行中）:\n"
            f"STDOUT={result.stdout}\nSTDERR={result.stderr}")
    print(f"  - 凭证已就绪: {username}（本地密码同 admin，可用 EAP_SVC_PASSWORD 环境变量覆盖）")


def register_app(spec: dict):
    status, payload = http(
        "POST", f"{APP_SVC}/internal/v1/apps",
        headers={"X-Internal-Secret": INTERNAL_SECRET},
        body={"appId": spec["app_id"], "appName": spec["app_name"],
              "appType": spec["app_type"], "contact": spec["contact"]})
    if status in (200, 201):
        print(f"  - 登记应用: {spec['code']} -> {spec['app_id']}")
    elif status == 409:
        print(f"  - 应用已登记，复用: {spec['code']} -> {spec['app_id']}")
    else:
        raise SystemExit(f"[FATAL] 登记应用失败: {status} {payload}")


def bind_app(spec: dict, tenant_id: str):
    status, payload = http(
        "POST", f"{APP_SVC}/internal/v1/apps/{spec['app_id']}/tenants",
        headers={"X-Internal-Secret": INTERNAL_SECRET},
        body={"tenantId": tenant_id})
    if status < 400:
        print(f"  - 绑定租户: {spec['code']} @ {tenant_id}")
    else:
        raise SystemExit(f"[FATAL] 绑定租户失败: {status} {payload}")


def self_check(spec: dict, tenant_id: str) -> dict:
    token, login_data = login(spec["username"], SVC_PASSWORD, spec["app_id"], tenant_id)
    status, payload = http(
        "GET", f"{APP_SVC}/internal/v1/apps/{spec['app_id']}/tenants/{tenant_id}/access",
        headers={"X-Internal-Secret": INTERNAL_SECRET})
    if status != 204:
        raise SystemExit(f"[FATAL] 准入自检失败 {spec['code']}: access status={status} {payload}")
    user_id = (login_data.get("user") or {}).get("user_id") or login_data.get("user_id")
    print(f"  - 自检通过: {spec['username']} 登录 token_len={len(token)}，准入 204")
    return {"token_preview": token[:24] + "...", "login_user_id": user_id}


# ----------------------------- 主流程 -----------------------------

def run_onboarding(check_only: bool):
    state = {"gateway": GW, "app_service": APP_SVC,
             "password_note": "local dev only; default equals admin demo password",
             "apps": {}}

    if check_only:
        if not STATE_PATH.exists():
            raise SystemExit(f"[FATAL] 状态文件不存在，请先运行 python onboard.py: {STATE_PATH}")
        saved = json.loads(STATE_PATH.read_text(encoding="utf-8"))
        for key, item in saved["apps"].items():
            self_check(item, item["tenant_id"])
        print("\n[OK] 全部应用登录与准入自检通过")
        return

    print(f"[1/6] 管理员登录: {ADMIN_USERNAME} @ {GW}")
    admin_token, _ = login(ADMIN_USERNAME, ADMIN_PASSWORD, CONSOLE_APP_ID)

    for idx, spec in enumerate(APP_SPECS, start=2):
        print(f"\n[{idx}/6] 处理应用: {spec['app_name']}（{spec['code']}）")
        tenant_id = ensure_tenant(admin_token, spec)
        user_id = ensure_user(admin_token, spec)
        ensure_member(admin_token, tenant_id, user_id, spec["username"])
        provision_credential(spec["username"], user_id)
        register_app(spec)
        bind_app(spec, tenant_id)
        check = self_check(spec, tenant_id)
        state["apps"][spec["key"]] = {
            "code": spec["code"],
            "app_id": spec["app_id"],
            "app_name": spec["app_name"],
            "app_type": spec["app_type"],
            "tenant_code": spec["tenant_code"],
            "tenant_id": tenant_id,
            "username": spec["username"],
            "user_id": user_id,
            "email": spec["email"],
            **check,
        }

    STATE_PATH.write_text(json.dumps(state, ensure_ascii=False, indent=2), encoding="utf-8")
    print(f"\n[OK] 入驻完成，状态已写入: {STATE_PATH}")
    print_summary(state)


def print_summary(state: dict):
    print("\n================ 入驻结果 ================")
    for key, app in state["apps"].items():
        print(f"- {app['app_name']}")
        print(f"    app_id      = {app['app_id']}")
        print(f"    tenant      = {app['tenant_code']} / {app['tenant_id']}")
        print(f"    svc account = {app['username']} / (本地密码见 EAP_SVC_PASSWORD，默认 eap123456)")
    print("==========================================")


def print_env():
    if not STATE_PATH.exists():
        raise SystemExit(f"[FATAL] 状态文件不存在，请先运行 python onboard.py: {STATE_PATH}")
    state = json.loads(STATE_PATH.read_text(encoding="utf-8"))
    mapping = {
        "wemini": [
            ("EAP_GATEWAY_URL", state["gateway"]),
            ("EAP_APP_ID", "app_id"),
            ("EAP_TENANT_ID", "tenant_id"),
            ("EAP_USERNAME", "username"),
            ("EAP_PASSWORD", "eap123456"),
        ],
        "reference_mall": [
            ("REF_GATEWAY_URL", state["gateway"]),
            ("REF_APP_ID", "app_id"),
            ("REF_TENANT_ID", "tenant_id"),
            ("REF_USERNAME", "username"),
            ("REF_PASSWORD", "eap123456"),
        ],
    }
    for key, pairs in mapping.items():
        app = state["apps"][key]
        print(f"# {app['app_name']}")
        for env_name, field in pairs:
            value = app[field] if field in app else field
            print(f"{env_name}={value}")
        print()


def main():
    parser = argparse.ArgumentParser(description="交易中心双业务应用入驻脚本")
    parser.add_argument("--check", action="store_true", help="仅执行登录/准入自检")
    parser.add_argument("--print-env", action="store_true", help="打印业务后端环境变量")
    args = parser.parse_args()
    if args.print_env:
        print_env()
    else:
        run_onboarding(check_only=args.check)


if __name__ == "__main__":
    try:
        main()
    except KeyboardInterrupt:
        sys.exit(130)
