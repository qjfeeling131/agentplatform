"""网关安全与可观测性测试：限流、安全响应头、Prometheus 指标端点。"""
import hashlib
import hmac
import sys
from pathlib import Path

from fastapi.responses import JSONResponse
from starlette.applications import Starlette
from starlette.routing import Route
from starlette.testclient import TestClient

BACKEND = Path(__file__).resolve().parents[1]
sys.path.insert(0, str(BACKEND))

from eap_platform.app import create_app  # noqa: E402
from services.gateway.main import (RateLimitMiddleware, SecurityHeadersMiddleware,  # noqa: E402
                                   signed_trade_context_headers)


class FakeDb:
    def init(self):
        return None

    def close(self):
        return None

    def ping(self):
        return True


async def ping(_request):
    return JSONResponse({"ok": True})


def build_client(limit: int) -> TestClient:
    app = Starlette(routes=[Route("/ping", ping), Route("/health", ping), Route("/metrics", ping)])
    app.add_middleware(RateLimitMiddleware, limit=limit)
    app.add_middleware(SecurityHeadersMiddleware)
    return TestClient(app)


def test_rate_limit_returns_429_with_envelope():
    client = build_client(limit=2)
    assert client.get("/ping").status_code == 200
    assert client.get("/ping").status_code == 200
    response = client.get("/ping")
    assert response.status_code == 429
    body = response.json()
    assert body["code"] == "RATE_LIMIT_001"
    assert response.headers["retry-after"] == "60"


def test_health_and_metrics_are_not_rate_limited():
    client = build_client(limit=1)
    assert client.get("/ping").status_code == 200
    assert client.get("/ping").status_code == 429
    assert client.get("/health").status_code == 200
    assert client.get("/metrics").status_code == 200


def test_security_headers_present():
    client = build_client(limit=10)
    response = client.get("/ping")
    assert response.headers["x-content-type-options"] == "nosniff"
    assert response.headers["x-frame-options"] == "DENY"
    assert response.headers["referrer-policy"] == "no-referrer"
    assert "permissions-policy" in response.headers


def test_trade_context_headers_use_shared_hmac_protocol(monkeypatch):
    monkeypatch.setenv("TRADE_INTERNAL_SECRET", "context-test-secret")
    headers = signed_trade_context_headers("app-1", "tenant-1", "trace-1", timestamp=1700000000)
    canonical = "v1.1700000000.app-1.tenant-1.trace-1".encode("utf-8")
    expected = hmac.new(b"context-test-secret", canonical, hashlib.sha256).hexdigest()
    assert headers == {
        "x-app-id": "app-1",
        "x-tenant-id": "tenant-1",
        "x-trace-id": "trace-1",
        "x-context-timestamp": "1700000000",
        "x-context-signature": expected,
    }


def test_service_exposes_prometheus_metrics():
    app = create_app("metrics-probe", FakeDb())
    with TestClient(app) as client:
        assert client.get("/health").status_code == 200
        response = client.get("/metrics")
    assert response.status_code == 200
    assert "eap_http_requests_total" in response.text
    assert "eap_http_request_duration_seconds" in response.text
