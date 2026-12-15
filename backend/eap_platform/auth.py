"""JWT 认证、可信租户上下文与权限校验。"""
import base64
import hashlib
import hmac
import json
import time

from fastapi import Depends, Header, Request

from . import config
from .errors import ApiError
from .rbac import has_permission, permissions_of, role_label


def _b64e(raw: bytes) -> str:
    return base64.urlsafe_b64encode(raw).rstrip(b"=").decode()


def _b64d(text: str) -> bytes:
    return base64.urlsafe_b64decode(text + "=" * (-len(text) % 4))


def _sign(data: str) -> str:
    digest = hmac.new(config.jwt_secret().encode(), data.encode(), hashlib.sha256).digest()
    return _b64e(digest)


def issue_access_token(claims: dict) -> str:
    now = int(time.time())
    payload = {
        "iss": config.JWT_ISSUER,
        "iat": now,
        "exp": now + config.access_token_ttl(),
        "typ": "access",
        **claims,
    }
    header = _b64e(json.dumps({"alg": "HS256", "typ": "JWT"}, separators=(",", ":")).encode())
    body = _b64e(json.dumps(payload, ensure_ascii=False, separators=(",", ":")).encode())
    return f"{header}.{body}.{_sign(header + '.' + body)}"


def decode_token(token: str) -> dict:
    parts = (token or "").split(".")
    if len(parts) != 3:
        raise ApiError.unauthenticated("身份凭证无效")
    expected = _sign(parts[0] + "." + parts[1])
    if not hmac.compare_digest(expected, parts[2]):
        raise ApiError.unauthenticated("身份凭证无效")
    try:
        payload = json.loads(_b64d(parts[1]).decode())
    except Exception:
        raise ApiError.unauthenticated("身份凭证无效")
    if payload.get("typ") != "access":
        raise ApiError.unauthenticated("身份凭证类型错误")
    if payload.get("exp") and time.time() > payload["exp"]:
        raise ApiError.token_expired()
    return payload


def auth_context(payload: dict) -> dict:
    roles = payload.get("roles") or []
    return {
        "user_id": payload.get("sub", ""),
        "tenant_id": payload.get("tenant_id", ""),
        "app_id": payload.get("app_id", ""),
        "session_id": payload.get("sid", ""),
        "username": payload.get("username", ""),
        "display_name": payload.get("display_name", ""),
        "roles": roles,
        "role_code": roles[0] if roles else "",
        "role_name": role_label(roles[0]) if roles else "",
        "permissions": payload.get("permissions") or permissions_of(roles),
    }


def current_auth(request: Request) -> dict:
    header = request.headers.get("authorization", "")
    if not header.lower().startswith("bearer "):
        raise ApiError.unauthenticated()
    payload = decode_token(header[7:].strip())
    ctx = auth_context(payload)
    if not ctx["tenant_id"]:
        raise ApiError.tenant_missing("身份凭证缺少租户上下文")
    # 可信租户上下文：只允许使用 Token 中的租户，禁止客户端 Header 覆盖
    client_tenant = request.headers.get("x-tenant-id")
    if client_tenant and client_tenant != ctx["tenant_id"]:
        raise ApiError.tenant_violation("客户端指定的租户与可信身份不一致")
    request.state.auth = ctx
    return ctx


def require(permission: str):
    def dependency(ctx: dict = Depends(current_auth)):
        if not has_permission(ctx.get("permissions"), permission):
            raise ApiError.forbidden()
        return ctx
    return dependency


def require_internal(x_internal_token: str = Header(default="")):
    if not hmac.compare_digest(x_internal_token or "", config.internal_token()):
        raise ApiError.unauthenticated("内部调用凭证无效")
    return True


def require_any(*permissions):
    def dependency(ctx: dict = Depends(current_auth)):
        for permission in permissions:
            if has_permission(ctx.get("permissions"), permission):
                return ctx
        raise ApiError.forbidden()
    return dependency
