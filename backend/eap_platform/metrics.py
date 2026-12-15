"""Prometheus 指标：统一采集 HTTP 请求量/延迟与 Outbox 投递结果。"""
import time

from prometheus_client import CONTENT_TYPE_LATEST, Counter, Histogram, generate_latest
from starlette.middleware.base import BaseHTTPMiddleware
from starlette.responses import Response

HTTP_REQUESTS = Counter(
    "eap_http_requests_total",
    "HTTP 请求总数",
    ["service", "method", "path", "status"],
)
HTTP_DURATION = Histogram(
    "eap_http_request_duration_seconds",
    "HTTP 请求耗时（秒）",
    ["service", "method", "path"],
    buckets=(0.005, 0.01, 0.025, 0.05, 0.1, 0.25, 0.5, 1.0, 2.5, 5.0, 10.0, 30.0, 60.0),
)
OUTBOX_PUBLISH = Counter(
    "eap_outbox_publish_total",
    "Outbox 事件投递结果",
    ["service", "status"],
)

_SKIP_PATHS = {"/metrics", "/health", "/openapi.json", "/docs"}


def _path_label(request, service_name: str) -> str:
    path = request.url.path
    if service_name == "gateway":
        parts = [p for p in path.split("/") if p]
        return "/" + "/".join(parts[:3]) if parts else "/"
    route = request.scope.get("route")
    return getattr(route, "path", None) or path


class MetricsMiddleware(BaseHTTPMiddleware):
    def __init__(self, app, service_name: str):
        super().__init__(app)
        self.service_name = service_name

    async def dispatch(self, request, call_next):
        if request.url.path in _SKIP_PATHS:
            return await call_next(request)
        started = time.perf_counter()
        status = 500
        try:
            response = await call_next(request)
            status = response.status_code
            return response
        finally:
            elapsed = time.perf_counter() - started
            path = _path_label(request, self.service_name)
            HTTP_REQUESTS.labels(self.service_name, request.method, path, str(status)).inc()
            HTTP_DURATION.labels(self.service_name, request.method, path).observe(elapsed)


def record_outbox(service_name: str, success: bool):
    OUTBOX_PUBLISH.labels(service_name, "success" if success else "failure").inc()


def metrics_response() -> Response:
    return Response(generate_latest(), media_type=CONTENT_TYPE_LATEST)
