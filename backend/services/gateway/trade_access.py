"""交易应用访问校验：有界缓存、短超时与依赖故障时 fail closed。"""
import collections
import threading
import time
from dataclasses import dataclass
from urllib.parse import quote

import httpx


@dataclass(frozen=True)
class AccessDecision:
    allowed: bool
    http_status: int
    code: str
    message: str


@dataclass(frozen=True)
class _CacheEntry:
    expires_at: float
    decision: AccessDecision


class TradeAccessAuthorizer:
    def __init__(self, base_url: str, internal_secret: str, *, timeout: float = 1.5,
                 success_ttl: float = 60.0, denial_ttl: float = 10.0,
                 max_entries: int = 1024, transport=None, clock=time.monotonic):
        self._base_url = base_url.rstrip("/")
        self._internal_secret = internal_secret
        self._success_ttl = max(0.0, float(success_ttl))
        self._denial_ttl = max(0.0, float(denial_ttl))
        self._max_entries = max(1, int(max_entries))
        self._clock = clock
        self._cache = collections.OrderedDict()
        self._lock = threading.Lock()
        self._closed = False
        self._client = httpx.AsyncClient(
            timeout=max(0.01, min(float(timeout), 2.0)),
            trust_env=False,
            transport=transport,
        )

    async def authorize(self, app_id: str, tenant_id: str) -> AccessDecision:
        key = (app_id, tenant_id)
        cached = self._cached(key)
        if cached is not None:
            return cached
        if self._closed:
            return self._unavailable()

        url = (
            f"{self._base_url}/internal/v1/apps/{quote(app_id, safe='')}"
            f"/tenants/{quote(tenant_id, safe='')}/access"
        )
        try:
            response = await self._client.get(
                url,
                headers={"X-Internal-Secret": self._internal_secret,
                         "Accept": "application/json"},
            )
        except Exception:
            return self._unavailable()

        if response.status_code == 200:
            try:
                body = response.json()
            except ValueError:
                return self._unavailable()
            if not isinstance(body, dict):
                return self._unavailable()
            if (body.get("appId") != app_id or body.get("tenantId") != tenant_id
                    or body.get("status") != "ACTIVE"):
                return self._unavailable()
            decision = AccessDecision(True, 200, "OK", "")
            self._store(key, decision, self._success_ttl)
            return decision

        if response.status_code == 403:
            try:
                body = response.json()
            except ValueError:
                body = {}
            if not isinstance(body, dict):
                body = {}
            decision = AccessDecision(
                False,
                403,
                body.get("bizCode") or body.get("code") or "APP_ACCESS_DENIED",
                body.get("message") or "应用或租户无权访问",
            )
            self._store(key, decision, self._denial_ttl)
            return decision

        return self._unavailable()

    async def aclose(self):
        if self._closed:
            return
        self._closed = True
        with self._lock:
            self._cache.clear()
        await self._client.aclose()

    def _cached(self, key):
        now = self._clock()
        with self._lock:
            entry = self._cache.get(key)
            if entry is None:
                return None
            if entry.expires_at <= now:
                self._cache.pop(key, None)
                return None
            self._cache.move_to_end(key)
            return entry.decision

    def _store(self, key, decision: AccessDecision, ttl: float):
        if ttl <= 0:
            return
        now = self._clock()
        with self._lock:
            expired = [cache_key for cache_key, entry in self._cache.items()
                       if entry.expires_at <= now]
            for cache_key in expired:
                self._cache.pop(cache_key, None)
            self._cache[key] = _CacheEntry(now + ttl, decision)
            self._cache.move_to_end(key)
            while len(self._cache) > self._max_entries:
                self._cache.popitem(last=False)

    @staticmethod
    def _unavailable() -> AccessDecision:
        return AccessDecision(
            False, 503, "APP_REGISTRY_UNAVAILABLE", "应用登记服务暂不可用，请稍后重试")
