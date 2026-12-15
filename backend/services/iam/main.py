"""IAM 身份认证服务：登录、Token、刷新、注销、应用与会话管理。

设计说明：Keycloak 作为企业身份基础设施可替换本服务的凭证校验；平台 IAM
只维护应用注册、身份映射与业务会话，不重复复制认证引擎。
"""
import os
import sys
from datetime import timedelta

sys.path.insert(0, os.path.dirname(os.path.dirname(os.path.dirname(os.path.abspath(__file__)))))

from fastapi import Body, Depends, Request

from eap_platform import (ApiError, PgDb, issue_access_token, new_id, new_opaque_token,
                          now_iso, ok, page_result, paging, require, current_auth,
                          require_internal)
from eap_platform import client, config
from eap_platform.audit import record_audit
from eap_platform.app import create_app
from eap_platform.rbac import permissions_of, role_label
from eap_platform.tools import hash_password, sha256_text, stable_uuid, utcnow, verify_password

db = PgDb("iam")

DEMO_PASSWORD = os.getenv("EAP_DEMO_PASSWORD", "eap123456")
DEMO_USERS = [
    ("admin", "平台管理员", "platform_admin"),
    ("pm", "林产品", "agent_pm"),
    ("dev", "陈开发", "agent_dev"),
    ("qa", "周测试", "agent_qa"),
    ("release", "赵发布", "release_manager"),
    ("user", "王业务", "business_user"),
    ("auditor", "刘审计", "auditor"),
]
TENANT_ID = stable_uuid("tenant", "xingchi")


def user_key(username: str) -> str:
    return stable_uuid("user", username)


def seed():
    with db.session(system=True) as s:
        if s.scalar("SELECT COUNT(1) FROM iam_credential") > 0:
            return
        password_hash = hash_password(DEMO_PASSWORD)
        for username, display, role in DEMO_USERS:
            user_id = user_key(username)
            s.execute(
                """INSERT INTO iam_credential(id, user_id, username, password_hash, status)
                   VALUES (%s, %s, %s, %s, 'ACTIVE')""",
                (new_id(), user_id, username, password_hash),
            )
            s.execute(
                """INSERT INTO iam_identity(id, user_id, identity_type, identity_value, provider)
                   VALUES (%s, %s, 'EMAIL', %s, 'LOCAL')""",
                (new_id(), user_id, f"{username}@xingchi.com"),
            )
        for app_code, app_name, client_id in (
            ("admin-console", "Agent 平台管理控制台", "eap-admin-console"),
            ("agentops-console", "AgentOps 运营控制台", "eap-agentops-console"),
        ):
            s.execute(
                """INSERT INTO iam_application(id, app_code, app_name, client_id, client_secret_hash)
                   VALUES (%s, %s, %s, %s, %s)""",
                (stable_uuid("app", app_code), app_code, app_name, client_id,
                 hash_password(os.getenv("EAP_DEMO_CLIENT_SECRET", "console-secret"))),
            )


app = create_app("iam", db, seed=seed, outbox=True)


def _user_profile(user_id: str) -> dict:
    profile = client.get(client.service("user", f"/internal/users/{user_id}"))
    if not profile:
        raise ApiError.not_found("用户档案不存在")
    return profile


def _memberships(user_id: str):
    return client.get(client.service("tenant", f"/internal/users/{user_id}/memberships")) or []


def _select_membership(memberships, tenant_id=None):
    active = [m for m in memberships if (m.get("status") or "").upper() == "ACTIVE"]
    if tenant_id:
        target = str(tenant_id).lower()
        for m in active:
            if str(m.get("tenant_id", "")).lower() == target:
                return m
        raise ApiError.tenant_missing("用户不属于该租户")
    if not active:
        raise ApiError.tenant_missing("用户尚未加入任何租户")
    return active[0]


def _issue_tokens(profile: dict, membership: dict, app_id: str = ""):
    tenant_id = membership["tenant_id"]
    roles = [membership.get("member_role") or "business_user"]
    session_id = new_id()
    refresh_token = new_opaque_token()
    expires_at = utcnow() + timedelta(seconds=config.refresh_token_ttl())
    claims = {
        "sub": profile["id"],
        "tenant_id": tenant_id,
        "username": profile.get("username") or "",
        "display_name": profile.get("display_name") or "",
        "roles": roles,
        "permissions": permissions_of(roles),
        "app_id": app_id,
        "sid": session_id,
    }
    with db.session(tenant_id=tenant_id) as s:
        s.execute(
            """INSERT INTO platform_session
                   (id, user_id, app_id, tenant_id, refresh_token_hash, expires_at)
               VALUES (%s, %s, %s, %s, %s, %s)""",
            (session_id, profile["id"], app_id or None, tenant_id,
             sha256_text(refresh_token), expires_at),
        )
    return {
        "access_token": issue_access_token(claims),
        "refresh_token": refresh_token,
        "token_type": "Bearer",
        "expires_in": config.access_token_ttl(),
        "user": {
            "user_id": profile["id"],
            "tenant_id": tenant_id,
            "tenant_name": membership.get("tenant_name", ""),
            "username": profile.get("username"),
            "display_name": profile.get("display_name"),
            "roles": roles,
            "role_code": roles[0],
            "role_name": role_label(roles[0]),
            "permissions": permissions_of(roles),
        },
    }


def _record_login(tenant_id, user_id, username, result, reason, request):
    payload = {
        "tenant_id": tenant_id,
        "user_id": user_id,
        "username": username,
        "result": result,
        "reason": reason,
        "source_ip": (request.headers.get("x-forwarded-for") if request else "") or "",
        "trace_id": getattr(request.state, "trace_id", "") if request else "",
    }
    with db.session(system=True) as s:
        from eap_platform.outbox import enqueue
        enqueue(s, "login", user_id or "", tenant_id, "audit.login", payload)


@app.post("/api/v1/iam/token")
def login(request: Request, payload: dict = Body(default=None)):
    payload = payload or {}
    username = str(payload.get("username") or "").strip()
    password = str(payload.get("password") or "")
    if not username or not password:
        raise ApiError.bad("请输入账号和密码")
    with db.session(system=True) as s:
        credential = s.fetch_one("SELECT * FROM iam_credential WHERE username=%s", (username,))
    if not credential or credential["status"] != "ACTIVE":
        raise ApiError.bad("账号不存在或已停用")
    locked_until = credential.get("locked_until")
    if locked_until and locked_until > utcnow():
        raise ApiError.bad("账号已锁定，请稍后重试")
    if not verify_password(password, credential["password_hash"]):
        with db.session(system=True) as s:
            attempts = int(credential.get("failed_attempts") or 0) + 1
            lock = None
            if attempts >= 5:
                lock = utcnow() + timedelta(minutes=15)
                attempts = 0
            s.execute(
                "UPDATE iam_credential SET failed_attempts=%s, locked_until=%s, updated_at=NOW() WHERE id=%s",
                (attempts, lock, credential["id"]),
            )
        _record_login(None, credential["user_id"], username, "FAILED", "密码错误", request)
        raise ApiError.bad("账号或密码错误")

    profile = _user_profile(credential["user_id"])
    membership = _select_membership(_memberships(profile["id"]), payload.get("tenant_id"))
    with db.session(system=True) as s:
        s.execute(
            "UPDATE iam_credential SET failed_attempts=0, locked_until=NULL, updated_at=NOW() WHERE id=%s",
            (credential["id"],),
        )
    result = _issue_tokens(profile, membership, payload.get("app_id") or "")
    _record_login(membership["tenant_id"], profile["id"], username, "SUCCESS", "", request)
    with db.session(tenant_id=membership["tenant_id"]) as s:
        record_audit(s, {"tenant_id": membership["tenant_id"], "user_id": profile["id"],
                         "username": username, "app_id": payload.get("app_id") or ""},
                     "iam.login", "platform_session", result["user"]["user_id"], after={"username": username})
    return ok(request, result)


@app.post("/api/v1/iam/token/refresh")
def refresh(request: Request, payload: dict = Body(default=None)):
    payload = payload or {}
    refresh_token = str(payload.get("refresh_token") or "")
    if not refresh_token:
        raise ApiError.bad("缺少 refresh_token")
    token_hash = sha256_text(refresh_token)
    with db.session(system=True) as s:
        session_row = s.fetch_one(
            "SELECT * FROM platform_session WHERE refresh_token_hash=%s", (token_hash,)
        )
    if not session_row or session_row["session_status"] != "ACTIVE" or session_row["expires_at"] < utcnow():
        raise ApiError.token_expired("刷新凭证无效或已过期")
    profile = _user_profile(str(session_row["user_id"]))
    memberships = _memberships(profile["id"])
    membership = _select_membership(memberships, str(session_row["tenant_id"]))
    new_refresh = new_opaque_token()
    new_expires = utcnow() + timedelta(seconds=config.refresh_token_ttl())
    with db.session(tenant_id=str(session_row["tenant_id"])) as s:
        s.execute(
            """UPDATE platform_session
               SET refresh_token_hash=%s, expires_at=%s, last_active_at=NOW()
               WHERE id=%s""",
            (sha256_text(new_refresh), new_expires, session_row["id"]),
        )
    roles = [membership.get("member_role") or "business_user"]
    claims = {
        "sub": profile["id"],
        "tenant_id": membership["tenant_id"],
        "username": profile.get("username") or "",
        "display_name": profile.get("display_name") or "",
        "roles": roles,
        "permissions": permissions_of(roles),
        "app_id": str(session_row.get("app_id") or ""),
        "sid": str(session_row["id"]),
    }
    return ok(request, {
        "access_token": issue_access_token(claims),
        "refresh_token": new_refresh,
        "token_type": "Bearer",
        "expires_in": config.access_token_ttl(),
    })


@app.post("/api/v1/iam/logout")
def logout(request: Request, ctx: dict = Depends(current_auth)):
    with db.session(tenant_id=ctx["tenant_id"]) as s:
        s.execute(
            """UPDATE platform_session SET session_status='REVOKED', revoked_at=NOW(), last_active_at=NOW()
               WHERE id=%s""",
            (ctx["session_id"],),
        )
        record_audit(s, ctx, "iam.logout", "platform_session", ctx["session_id"])
    return ok(request, {"logged_out": True})


@app.get("/api/v1/iam/me")
def me(request: Request, ctx: dict = Depends(current_auth)):
    tenant = client.get_soft(client.service("tenant", f"/internal/tenants/{ctx['tenant_id']}"), {}) or {}
    return ok(request, {
        "user_id": ctx["user_id"],
        "tenant_id": ctx["tenant_id"],
        "tenant_name": tenant.get("tenant_name", ""),
        "username": ctx["username"],
        "display_name": ctx["display_name"],
        "roles": ctx["roles"],
        "role_code": ctx["role_code"],
        "role_name": ctx["role_name"],
        "permissions": ctx["permissions"],
        "app_id": ctx["app_id"],
    })


@app.get("/api/v1/iam/applications")
def list_applications(request: Request, ctx: dict = Depends(require("tenant:read"))):
    with db.session(system=True) as s:
        rows = s.fetch_all("SELECT * FROM iam_application ORDER BY created_at")
    return ok(request, [{
        "id": str(r["id"]), "app_code": r["app_code"], "app_name": r["app_name"],
        "client_id": r["client_id"], "status": r["status"],
    } for r in rows])


@app.get("/api/v1/iam/sessions")
def list_sessions(request: Request, page: int = 1, page_size: int = 20,
                  ctx: dict = Depends(require("tenant:read"))):
    page, page_size, offset = paging(page, page_size)
    with db.session(tenant_id=ctx["tenant_id"]) as s:
        total = s.scalar(
            "SELECT COUNT(1) FROM platform_session WHERE tenant_id=%s", (ctx["tenant_id"],)
        )
        rows = s.fetch_all(
            """SELECT * FROM platform_session WHERE tenant_id=%s
               ORDER BY created_at DESC LIMIT %s OFFSET %s""",
            (ctx["tenant_id"], page_size, offset),
        )
    return page_result(request, [{
        "id": str(r["id"]), "user_id": str(r["user_id"]), "session_status": r["session_status"],
        "last_active_at": r["last_active_at"].isoformat() if r["last_active_at"] else None,
        "expires_at": r["expires_at"].isoformat() if r["expires_at"] else None,
        "created_at": r["created_at"].isoformat() if r["created_at"] else None,
    } for r in rows], total, page, page_size)


@app.delete("/api/v1/iam/sessions/{session_id}")
def revoke_session(session_id: str, request: Request, ctx: dict = Depends(require("tenant:read"))):
    with db.session(tenant_id=ctx["tenant_id"]) as s:
        cur = s.execute(
            """UPDATE platform_session SET session_status='REVOKED', revoked_at=NOW()
               WHERE id=%s AND tenant_id=%s""",
            (session_id, ctx["tenant_id"]),
        )
        if cur.rowcount == 0:
            raise ApiError.not_found("会话不存在")
        record_audit(s, ctx, "iam.session.revoke", "platform_session", session_id)
    return ok(request, {"revoked": True})


@app.get("/api/v1/iam/health-info")
def health_info(request: Request):
    return ok(request, {"service": "iam", "auth_provider": os.getenv("EAP_AUTH_PROVIDER", "LOCAL"), "time": now_iso()})


# ------------------------------ 内部接口 ------------------------------
@app.post("/internal/iam/credentials")
def provision_credential(request: Request, payload: dict = Body(default=None),
                         _: bool = Depends(require_internal)):
    payload = payload or {}
    user_id = payload.get("user_id")
    username = str(payload.get("username") or "").strip()
    if not user_id or not username:
        raise ApiError.bad("user_id 与 username 必填")
    password_hash = hash_password(payload.get("password") or DEMO_PASSWORD)
    with db.session(system=True) as s:
        existing = s.fetch_one("SELECT * FROM iam_credential WHERE username=%s", (username,))
        if existing:
            s.execute(
                "UPDATE iam_credential SET password_hash=%s, status='ACTIVE', updated_at=NOW() WHERE id=%s",
                (password_hash, existing["id"]),
            )
            credential_id = str(existing["id"])
        else:
            credential_id = new_id()
            s.execute(
                """INSERT INTO iam_credential(id, user_id, username, password_hash, status)
                   VALUES (%s, %s, %s, %s, 'ACTIVE')""",
                (credential_id, user_id, username, password_hash),
            )
    return ok(request, {"id": credential_id, "user_id": user_id, "username": username})
