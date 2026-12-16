"""API Gateway：统一入口（http://localhost:3000），按 /api/v1/{service} 路由并透传 SSE。"""
import collections
import hashlib
import hmac
import os
import sys
import threading
import time
import uuid

sys.path.insert(0, os.path.dirname(os.path.dirname(os.path.dirname(os.path.abspath(__file__)))))

import httpx
from fastapi import FastAPI, Request
from fastapi.middleware.cors import CORSMiddleware
from fastapi.responses import JSONResponse, StreamingResponse
from starlette.middleware.base import BaseHTTPMiddleware

from eap_platform import config
from eap_platform.auth import decode_token
from eap_platform.metrics import MetricsMiddleware, metrics_response
from eap_platform.openapi import merged_spec
from eap_platform.response import TraceMiddleware

ROUTES = [
    ("/api/v1/iam", "iam"),
    ("/api/v1/users", "user"),
    ("/api/v1/tenants", "tenant"),
    ("/api/v1/files", "file"),
    ("/api/v1/notifications", "notification"),
    ("/api/v1/audits", "audit"),
    ("/api/v1/agent-registry", "agent-registry"),
    ("/api/v1/agent-lifecycle", "agent-lifecycle"),
    ("/api/v1/agent-execution", "agent-execution"),
    ("/api/v1/agentops", "agentops"),
    ("/api/v1/release-manager", "release-manager"),
    ("/api/v1/orders", "order"),
    ("/api/v1/payments", "payment"),
    ("/api/v1/refunds", "payment"),
]

ALIASES = {
    "/api/v1/auth/login": "/api/v1/iam/token",
    "/api/v1/auth/me": "/api/v1/iam/me",
    "/api/v1/auth/logout": "/api/v1/iam/logout",
    "/api/v1/auth/refresh": "/api/v1/iam/token/refresh",
}

PUBLIC_PATHS = {"/health", "/metrics", "/openapi.json", "/api-contract", "/"}


def resolve(path: str):
    for prefix, service in ROUTES:
        if path == prefix or path.startswith(prefix + "/"):
            return service
    return None


def _trace(request: Request) -> str:
    return getattr(request.state, "trace_id", "") or request.headers.get("x-trace-id", "")


def _error(request: Request, status: int, code: str, message: str, headers=None):
    return JSONResponse(
        {"code": code, "message": message, "data": None, "trace_id": _trace(request)},
        status_code=status, headers=headers,
    )


def _trade_signature(secret: str, timestamp: str, method: str, path: str,
                     app_id: str, tenant_id: str) -> str:
    """与 Java 交易服务约定的内部请求签名：timestamp.method.path.app.tenant。"""
    payload = ".".join([timestamp, method.upper(), path, app_id, tenant_id])
    return hmac.new(secret.encode(), payload.encode(), hashlib.sha256).hexdigest()


class MemoryRateLimiter:
    """单进程滑动窗口限流；多副本部署时应配置 Redis 共享限流。"""

    def __init__(self, window: float):
        self._hits = collections.defaultdict(collections.deque)
        self._lock = threading.Lock()

    async def allow(self, key: str, limit: int, window: float) -> bool:
        now = time.monotonic()
        with self._lock:
            queue = self._hits[key]
            while queue and now - queue[0] > window:
                queue.popleft()
            allowed = len(queue) < limit
            if allowed:
                queue.append(now)
            if len(self._hits) > 20000:
                for stale in [k for k, v in self._hits.items() if not v][:5000]:
                    self._hits.pop(stale, None)
        return allowed


_RATE_LIMIT_LUA = """
local key = KEYS[1]
local now = tonumber(ARGV[1])
local window = tonumber(ARGV[2])
local limit = tonumber(ARGV[3])
local member = ARGV[4]
redis.call('ZREMRANGEBYSCORE', key, 0, now - window)
redis.call('ZADD', key, now, member)
local count = redis.call('ZCARD', key)
redis.call('PEXPIRE', key, window + 1000)
if count > limit then
  redis.call('ZREM', key, member)
  return 0
end
return 1
"""


class RedisRateLimiter:
    """基于 Redis Sorted Set 的滑动窗口，支持多副本共享限流。"""

    def __init__(self, url: str):
        from redis.asyncio import Redis
        self._redis = Redis.from_url(url, decode_responses=True)
        self._script = self._redis.register_script(_RATE_LIMIT_LUA)

    async def allow(self, key: str, limit: int, window: float) -> bool:
        now_ms = int(time.time() * 1000)
        member = f"{now_ms}-{uuid.uuid4().hex}"
        result = await self._script(
            keys=[f"eap:rate:{key}"],
            args=[now_ms, int(window * 1000), limit, member],
        )
        return bool(result)


class HybridRateLimiter:
    """优先 Redis，异常时自动退回进程内限流，避免限流组件故障拖垮网关。"""

    def __init__(self, redis_url: str, window: float):
        self._memory = MemoryRateLimiter(window)
        self._redis = None
        self._redis_disabled = False
        if redis_url:
            try:
                self._redis = RedisRateLimiter(redis_url)
                print(f"[gateway] rate limiter: redis ({redis_url})", flush=True)
            except Exception as exc:
                print(f"[gateway] redis limiter init failed, fallback to memory: {exc!r}", flush=True)
        else:
            print("[gateway] rate limiter: memory (single replica)", flush=True)

    async def allow(self, key: str, limit: int, window: float) -> bool:
        if self._redis is not None and not self._redis_disabled:
            try:
                return await self._redis.allow(key, limit, window)
            except Exception as exc:
                self._redis_disabled = True
                print(f"[gateway] redis limiter failed, fallback to memory: {exc!r}", flush=True)
        return await self._memory.allow(key, limit, window)


class RateLimitMiddleware(BaseHTTPMiddleware):
    """滑动窗口限流：默认每客户端每分钟 600 次，0 表示关闭。"""

    def __init__(self, app, limit: int, window: float = 60.0, redis_url: str = ""):
        super().__init__(app)
        self.limit = limit
        self.window = window
        self.limiter = HybridRateLimiter(redis_url, window)

    @staticmethod
    def _key(request: Request) -> str:
        host = request.client.host if request.client else "-"
        auth = request.headers.get("authorization", "")
        if auth:
            return host + ":" + hashlib.sha256(auth.encode()).hexdigest()[:12]
        return host

    async def dispatch(self, request, call_next):
        if self.limit <= 0 or request.url.path in PUBLIC_PATHS:
            return await call_next(request)
        key = self._key(request)
        if not await self.limiter.allow(key, self.limit, self.window):
            return _error(request, 429, "RATE_LIMIT_001", "请求过于频繁，请稍后重试",
                          {"Retry-After": str(int(self.window))})
        return await call_next(request)


class SecurityHeadersMiddleware(BaseHTTPMiddleware):
    async def dispatch(self, request, call_next):
        response = await call_next(request)
        response.headers.setdefault("X-Content-Type-Options", "nosniff")
        response.headers.setdefault("X-Frame-Options", "DENY")
        response.headers.setdefault("Referrer-Policy", "no-referrer")
        response.headers.setdefault("Permissions-Policy", "geolocation=(), microphone=(), camera=()")
        if request.url.scheme == "https":
            response.headers.setdefault("Strict-Transport-Security", "max-age=31536000; includeSubDomains")
        return response


app = FastAPI(title="EAP API Gateway", docs_url=None, redoc_url=None, openapi_url=None,
              description="统一入口：路由、认证透传、限流、契约与指标")
app.add_middleware(TraceMiddleware)
app.add_middleware(MetricsMiddleware, service_name="gateway")
app.add_middleware(
    CORSMiddleware,
    allow_origins=["*"],
    allow_credentials=True,
    allow_methods=["*"],
    allow_headers=["*"],
    expose_headers=["x-trace-id"],
)
app.add_middleware(RateLimitMiddleware, limit=int(config.env("EAP_GATEWAY_RATE_LIMIT", "600")),
                   redis_url=config.redis_url())
app.add_middleware(SecurityHeadersMiddleware)


@app.get("/health")
def health():
    return {"status": "ok", "service": "gateway",
            "routes": {name: config.service_url(name) for _, name in ROUTES}}


@app.get("/metrics", include_in_schema=False)
def metrics():
    return metrics_response()


@app.get("/openapi.json", include_in_schema=False)
def openapi_contract():
    return merged_spec()


@app.get("/api-contract", include_in_schema=False)
def api_contract():
    spec = merged_spec()
    return {"openapi": spec["openapi"], "title": spec["info"]["title"],
            "path_count": len(spec["paths"]), "tags": [t["name"] for t in spec["tags"]]}


@app.get("/")
def root():
    return {
        "name": "EAP Agent 管理平台",
        "architecture": "microservices + dual engine + PostgreSQL RLS",
        "gateway": "http://localhost:3000",
        "services": sorted({name for _, name in ROUTES}),
        "openapi": "/openapi.json",
        "metrics": "/metrics",
    }


@app.api_route("/api/v1/{full_path:path}",
               methods=["GET", "POST", "PUT", "DELETE", "PATCH", "OPTIONS"])
async def proxy(full_path: str, request: Request):
    path = "/api/v1/" + full_path
    if path in ALIASES:
        path = ALIASES[path]
    service = resolve(path)
    if not service:
        return _error(request, 404, "RESOURCE_001", "接口不存在")
    url = config.service_url(service) + path
    if request.url.query:
        url += "?" + request.url.query

    blocked = {"host", "content-length", "connection", "transfer-encoding", "accept-encoding",
               "x-internal-token", "x-tenant-id", "x-eap-timestamp", "x-eap-signature"}
    headers = {k: v for k, v in request.headers.items() if k.lower() not in blocked}
    headers["x-trace-id"] = _trace(request)

    # 公共交易服务（订单中心/支付中心）信任网关注入的应用上下文：
    # 从 EAP 访问令牌解析 app_id / tenant_id，注入 X-App-Id / X-Tenant-Id，
    # 下游 Java 服务不再接收客户端伪造的租户头（已在 blocked 中剔除）。
    if service in ("order", "payment"):
        auth_header = request.headers.get("authorization", "")
        if not auth_header.lower().startswith("bearer "):
            return _error(request, 401, "AUTH_001", "缺少身份凭证")
        try:
            payload = decode_token(auth_header[7:].strip())
        except Exception:
            return _error(request, 401, "AUTH_002", "身份凭证无效或已过期")
        app_id = payload.get("app_id") or ""
        tenant_id = payload.get("tenant_id") or ""
        if not app_id or not tenant_id:
            return _error(request, 401, "AUTH_003", "身份凭证缺少应用或租户上下文")
        headers["x-app-id"] = app_id
        headers["x-tenant-id"] = tenant_id
        timestamp = str(int(time.time()))
        headers["x-eap-timestamp"] = timestamp
        headers["x-eap-signature"] = _trade_signature(
            config.trade_gateway_secret(), timestamp, request.method, path, app_id, tenant_id,
        )

    body = await request.body()

    client = httpx.AsyncClient(timeout=None, trust_env=False)
    try:
        upstream = client.build_request(request.method, url, headers=headers, content=body)
        response = await client.send(upstream, stream=True)
    except Exception as exc:
        print(f"[gateway] upstream error {url}: {exc!r}", flush=True)
        await client.aclose()
        return _error(request, 502, "UPSTREAM_001", "下游服务暂不可用，请稍后重试")

    skip = {"content-length", "transfer-encoding", "connection", "content-encoding",
            "date", "server", "keep-alive"}
    response_headers = {k: v for k, v in response.headers.items() if k.lower() not in skip}

    async def stream_body():
        try:
            async for chunk in response.aiter_raw():
                yield chunk
        finally:
            await response.aclose()
            await client.aclose()

    return StreamingResponse(stream_body(), status_code=response.status_code,
                             headers=response_headers)
