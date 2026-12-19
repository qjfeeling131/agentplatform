"""交易应用访问校验器独立单元测试，不依赖真实网络。"""
import asyncio
import sys
from pathlib import Path

import httpx

BACKEND = Path(__file__).resolve().parents[1]
sys.path.insert(0, str(BACKEND))

from services.gateway.trade_access import TradeAccessAuthorizer  # noqa: E402


def run(coro):
    return asyncio.run(coro)


def active_body(app_id="app-1", tenant_id="tenant-1"):
    return {"appId": app_id, "tenantId": tenant_id, "status": "ACTIVE"}


def test_valid_access_and_escaped_path():
    async def scenario():
        seen = []

        def handler(request):
            seen.append(request)
            return httpx.Response(200, json=active_body("app/a", "租户 1"))

        authorizer = TradeAccessAuthorizer(
            "http://app-service:8084", "secret", transport=httpx.MockTransport(handler))
        decision = await authorizer.authorize("app/a", "租户 1")
        await authorizer.aclose()

        assert decision.allowed is True
        assert decision.http_status == 200
        assert len(seen) == 1
        request = seen[0]
        assert request.headers["x-internal-secret"] == "secret"
        assert b"app%2Fa" in request.url.raw_path
        assert b"%E7%A7%9F%E6%88%B7%201" in request.url.raw_path
        assert request.url.raw_path.endswith(b"/access")

    run(scenario())


def test_registry_denial_is_returned_as_403():
    async def scenario():
        def handler(_request):
            return httpx.Response(403, json={
                "bizCode": "APP_BINDING_NOT_FOUND", "message": "绑定不存在"})

        authorizer = TradeAccessAuthorizer(
            "http://app-service:8084", "secret", transport=httpx.MockTransport(handler))
        decision = await authorizer.authorize("app-1", "tenant-1")
        await authorizer.aclose()

        assert decision.allowed is False
        assert decision.http_status == 403
        assert decision.code == "APP_BINDING_NOT_FOUND"
        assert decision.message == "绑定不存在"

    run(scenario())


def test_success_and_denial_responses_are_cached():
    async def scenario():
        calls = []

        def handler(request):
            calls.append(request.url.path)
            if "/allowed/" in request.url.path:
                return httpx.Response(200, json=active_body("allowed", "tenant-1"))
            return httpx.Response(403, json={"bizCode": "APP_ACCESS_DENIED"})

        authorizer = TradeAccessAuthorizer(
            "http://app-service:8084", "secret", transport=httpx.MockTransport(handler))
        first = await authorizer.authorize("allowed", "tenant-1")
        second = await authorizer.authorize("allowed", "tenant-1")
        denied_first = await authorizer.authorize("denied", "tenant-1")
        denied_second = await authorizer.authorize("denied", "tenant-1")
        await authorizer.aclose()

        assert first == second
        assert denied_first == denied_second
        assert len(calls) == 2

    run(scenario())


def test_expired_cache_entry_is_rechecked():
    async def scenario():
        now = [100.0]
        calls = []

        def handler(_request):
            calls.append(1)
            return httpx.Response(200, json=active_body())

        authorizer = TradeAccessAuthorizer(
            "http://app-service:8084", "secret", success_ttl=5,
            transport=httpx.MockTransport(handler), clock=lambda: now[0])
        await authorizer.authorize("app-1", "tenant-1")
        now[0] = 104.9
        await authorizer.authorize("app-1", "tenant-1")
        assert len(calls) == 1

        now[0] = 105.0
        await authorizer.authorize("app-1", "tenant-1")
        await authorizer.aclose()
        assert len(calls) == 2

    run(scenario())


def test_dependency_failure_and_bad_status_fail_closed_without_caching():
    async def scenario():
        attempts = []

        def handler(request):
            attempts.append(request)
            if len(attempts) == 1:
                raise httpx.ConnectError("offline", request=request)
            return httpx.Response(500, json={"message": "unavailable"})

        authorizer = TradeAccessAuthorizer(
            "http://app-service:8084", "secret", transport=httpx.MockTransport(handler))
        network_error = await authorizer.authorize("app-1", "tenant-1")
        bad_status = await authorizer.authorize("app-1", "tenant-1")
        await authorizer.aclose()

        assert network_error.http_status == 503
        assert network_error.code == "APP_REGISTRY_UNAVAILABLE"
        assert bad_status.http_status == 503
        assert len(attempts) == 2

    run(scenario())


def test_cache_has_a_strict_lru_bound():
    async def scenario():
        def handler(request):
            app_id = request.url.path.split("/")[4]
            return httpx.Response(200, json=active_body(app_id, "tenant-1"))

        authorizer = TradeAccessAuthorizer(
            "http://app-service:8084", "secret", max_entries=2,
            transport=httpx.MockTransport(handler))
        await authorizer.authorize("app-1", "tenant-1")
        await authorizer.authorize("app-2", "tenant-1")
        await authorizer.authorize("app-3", "tenant-1")

        assert len(authorizer._cache) == 2
        assert ("app-1", "tenant-1") not in authorizer._cache
        await authorizer.aclose()

    run(scenario())
