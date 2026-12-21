"""应用级访问准入（TradeAccessAuthorizer）单元测试。

异步逻辑通过 asyncio.run 驱动，不引入额外测试依赖。
"""
import asyncio

import httpx
import pytest

from services.gateway.trade_access import TradeAccessAuthorizer, TradeAccessUnavailable

APP_ID = "app-1"
TENANT_ID = "tenant-1"


class FakeClock:
    def __init__(self) -> None:
        self.value = 1000.0

    def __call__(self) -> float:
        return self.value

    def advance(self, seconds: float) -> None:
        self.value += seconds


def authorizer(handler, clock=None, **kwargs):
    transport = httpx.MockTransport(handler)
    client = httpx.AsyncClient(transport=transport)
    return TradeAccessAuthorizer(
        base_url="http://app-service:8084",
        secret="test-secret",
        client=client,
        now=clock or FakeClock(),
        **kwargs,
    ), client


def test_allows_when_registry_returns_no_content():
    calls = []

    def handler(request: httpx.Request) -> httpx.Response:
        calls.append(request)
        assert request.headers["X-Internal-Secret"] == "test-secret"
        assert request.url.path == f"/internal/v1/apps/{APP_ID}/tenants/{TENANT_ID}/access"
        return httpx.Response(204)

    auth, client = authorizer(handler)
    try:
        assert asyncio.run(auth.authorize(APP_ID, TENANT_ID)) is True
        assert len(calls) == 1
    finally:
        asyncio.run(client.aclose())


def test_denies_when_registry_returns_forbidden():
    auth, client = authorizer(lambda request: httpx.Response(403))
    try:
        assert asyncio.run(auth.authorize(APP_ID, TENANT_ID)) is False
    finally:
        asyncio.run(client.aclose())


def test_allow_result_is_cached_until_ttl_expires():
    clock = FakeClock()
    calls = []

    def handler(request: httpx.Request) -> httpx.Response:
        calls.append(request)
        return httpx.Response(204)

    auth, client = authorizer(handler, clock=clock, allow_ttl=60)
    try:
        assert asyncio.run(auth.authorize(APP_ID, TENANT_ID)) is True
        assert asyncio.run(auth.authorize(APP_ID, TENANT_ID)) is True
        assert len(calls) == 1

        clock.advance(61)
        assert asyncio.run(auth.authorize(APP_ID, TENANT_ID)) is True
        assert len(calls) == 2
    finally:
        asyncio.run(client.aclose())


def test_deny_result_uses_shorter_ttl_and_recovers_after_unbind():
    clock = FakeClock()
    decisions = iter([403, 204])

    def handler(request: httpx.Request) -> httpx.Response:
        return httpx.Response(next(decisions))

    auth, client = authorizer(handler, clock=clock, deny_ttl=10)
    try:
        assert asyncio.run(auth.authorize(APP_ID, TENANT_ID)) is False
        clock.advance(11)
        assert asyncio.run(auth.authorize(APP_ID, TENANT_ID)) is True
    finally:
        asyncio.run(client.aclose())


@pytest.mark.parametrize("response", [
    httpx.Response(500),
    httpx.Response(200, json={"unexpected": True}),
    httpx.Response(404),
])
def test_unexpected_registry_response_fails_closed(response):
    auth, client = authorizer(lambda request: response)
    try:
        with pytest.raises(TradeAccessUnavailable):
            asyncio.run(auth.authorize(APP_ID, TENANT_ID))
    finally:
        asyncio.run(client.aclose())


def test_network_error_fails_closed():
    def handler(request: httpx.Request) -> httpx.Response:
        raise httpx.ConnectTimeout("boom", request=request)

    auth, client = authorizer(handler)
    try:
        with pytest.raises(TradeAccessUnavailable):
            asyncio.run(auth.authorize(APP_ID, TENANT_ID))
    finally:
        asyncio.run(client.aclose())


def test_cache_is_bounded_and_evicts_least_recently_used():
    clock = FakeClock()
    calls = []

    def handler(request: httpx.Request) -> httpx.Response:
        calls.append(request.url.path)
        return httpx.Response(204)

    auth, client = authorizer(handler, clock=clock, max_entries=2)
    try:
        for tenant in ("t1", "t2"):
            asyncio.run(auth.authorize(APP_ID, tenant))
        # 访问 t1 使其成为最近使用，再写入 t3 触发 LRU 淘汰 t2。
        asyncio.run(auth.authorize(APP_ID, "t1"))
        asyncio.run(auth.authorize(APP_ID, "t3"))
        assert len(calls) == 3

        asyncio.run(auth.authorize(APP_ID, "t1"))
        assert len(calls) == 3
        asyncio.run(auth.authorize(APP_ID, "t2"))
        assert len(calls) == 4
    finally:
        asyncio.run(client.aclose())
