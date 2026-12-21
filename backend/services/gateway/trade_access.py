"""交易服务的应用级访问准入。

网关在注入 X-App-Id / X-Tenant-Id 之前调用 app-service 校验「应用 + 租户绑定」是否有效。
设计要点：

* 依赖调用超时上限很短（默认 1.5s），避免登记服务抖动拖垮交易主链路；
* 允许结果缓存 60s、拒绝结果缓存 10s，既降低调用量又能及时响应解绑；
* 缓存容量有界（默认 1024），超出按 LRU 淘汰；
* 依赖异常、超时、非 204/403 响应一律 fail closed，由调用方返回 503，绝不继续转发。
"""
from __future__ import annotations

import asyncio
import time
from collections import OrderedDict
from typing import Callable, Optional
from urllib.parse import quote

import httpx


class TradeAccessUnavailable(RuntimeError):
    """应用登记服务不可用或返回非预期响应。调用方必须拒绝继续转发。"""


class TradeAccessAuthorizer:
    def __init__(
        self,
        base_url: str,
        secret: str,
        timeout: float = 1.5,
        allow_ttl: float = 60.0,
        deny_ttl: float = 10.0,
        max_entries: int = 1024,
        client: Optional[httpx.AsyncClient] = None,
        now: Optional[Callable[[], float]] = None,
    ):
        self._base_url = base_url.rstrip("/")
        self._secret = secret
        self._timeout = timeout
        self._allow_ttl = allow_ttl
        self._deny_ttl = deny_ttl
        self._max_entries = max(1, max_entries)
        self._client = client
        self._owns_client = client is None
        self._now = now or time.monotonic
        self._cache: "OrderedDict[tuple[str, str], tuple[bool, float]]" = OrderedDict()

    async def authorize(self, app_id: str, tenant_id: str) -> bool:
        """返回是否允许访问；依赖异常时抛出 TradeAccessUnavailable。"""
        key = (app_id, tenant_id)
        cached = self._cached(key)
        if cached is not None:
            return cached
        allowed = await self._query(app_id, tenant_id)
        self._store(key, allowed)
        return allowed

    async def aclose(self) -> None:
        if self._client is not None and self._owns_client:
            await self._client.aclose()
        self._client = None

    # ---------------------------- 内部实现 ----------------------------

    def _cached(self, key: tuple[str, str]) -> Optional[bool]:
        entry = self._cache.get(key)
        if entry is None:
            return None
        granted, expires_at = entry
        if expires_at <= self._now():
            self._cache.pop(key, None)
            return None
        self._cache.move_to_end(key)
        return granted

    def _store(self, key: tuple[str, str], granted: bool) -> None:
        ttl = self._allow_ttl if granted else self._deny_ttl
        self._cache[key] = (granted, self._now() + ttl)
        self._cache.move_to_end(key)
        while len(self._cache) > self._max_entries:
            self._cache.popitem(last=False)

    async def _query(self, app_id: str, tenant_id: str) -> bool:
        url = (
            self._base_url
            + "/internal/v1/apps/"
            + quote(str(app_id), safe="")
            + "/tenants/"
            + quote(str(tenant_id), safe="")
            + "/access"
        )
        client = self._ensure_client()
        try:
            response = await client.get(
                url,
                headers={"X-Internal-Secret": self._secret},
                timeout=self._timeout,
            )
        except (httpx.HTTPError, asyncio.TimeoutError) as exc:
            raise TradeAccessUnavailable(f"应用登记服务调用失败: {exc!r}") from exc

        if response.status_code == 204:
            return True
        if response.status_code == 403:
            return False
        raise TradeAccessUnavailable(
            f"应用登记服务响应异常: HTTP {response.status_code}"
        )

    def _ensure_client(self) -> httpx.AsyncClient:
        if self._client is None:
            self._client = httpx.AsyncClient(timeout=self._timeout, trust_env=False)
        return self._client
