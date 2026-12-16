"""共享能力单元测试：JWT、RBAC、密码哈希、版本与灰度分桶。"""
import time

import pytest

from eap_platform import config
from eap_platform.auth import auth_context, decode_token, issue_access_token
from eap_platform.errors import ApiError
from eap_platform.rbac import has_permission, permissions_of
from eap_platform.tools import hash_password, stable_uuid, verify_password, version_bump


def test_jwt_roundtrip_and_claims():
    token = issue_access_token({
        "sub": stable_uuid("user", "admin"),
        "tenant_id": stable_uuid("tenant", "xingchi"),
        "username": "admin",
        "roles": ["platform_admin"],
        "app_id": "eap-admin-console",
        "sid": "session-1",
    })
    payload = decode_token(token)
    ctx = auth_context(payload)
    assert ctx["user_id"] == stable_uuid("user", "admin")
    assert ctx["tenant_id"] == stable_uuid("tenant", "xingchi")
    assert ctx["permissions"] == ["*"]
    assert ctx["role_name"] == "平台管理员"


def test_jwt_invalid_and_expired():
    with pytest.raises(ApiError) as exc:
        decode_token("not-a-token")
    assert exc.value.code == "AUTH_001"

    original = config.access_token_ttl
    config.access_token_ttl = lambda: -1
    try:
        token = issue_access_token({"sub": stable_uuid("user", "admin"),
                                    "tenant_id": stable_uuid("tenant", "xingchi"),
                                    "roles": ["business_user"]})
    finally:
        config.access_token_ttl = original
    with pytest.raises(ApiError) as exc:
        decode_token(token)
    assert exc.value.code == "AUTH_002"


def test_rbac_permissions():
    assert has_permission(permissions_of("platform_admin"), "agent:write")
    assert has_permission(permissions_of("agent_pm"), "agent:write")
    assert not has_permission(permissions_of("business_user"), "agent:write")
    assert has_permission(permissions_of("business_user"), "execution:invoke")
    assert not has_permission(permissions_of("auditor"), "release:write")


def test_password_hash_and_verify():
    stored = hash_password("eap123456")
    assert stored.startswith("pbkdf2$")
    assert verify_password("eap123456", stored)
    assert not verify_password("wrong", stored)


def test_trade_gateway_signature_contract():
    from services.gateway.main import _trade_signature

    signature = _trade_signature("secret", "1700000000", "post",
                                 "/api/v1/orders", "app-1", "tenant-1")
    assert signature == "3cdef51b861cad5ba8746126ce2b976fdb189aaef50f5dd5d3bf0fa59de82113"
    assert signature == _trade_signature("secret", "1700000000", "POST",
                                         "/api/v1/orders", "app-1", "tenant-1")
    assert signature != _trade_signature("secret", "1700000000", "POST",
                                         "/api/v1/payments", "app-1", "tenant-1")


def test_version_bump():
    assert version_bump("1.0.0") == "1.0.1"
    assert version_bump("1.9.9") == "1.9.10"
    assert version_bump("v1") == "1.0.1"


def test_gray_bucket_is_stable():
    from services.release_manager.main import _bucket
    tenant = stable_uuid("tenant", "xingchi")
    agent = stable_uuid("agent", "customer_service")
    first = _bucket(tenant, stable_uuid("user", "user"), agent)
    second = _bucket(tenant, stable_uuid("user", "user"), agent)
    assert first == second
    assert 0 <= first < 100
