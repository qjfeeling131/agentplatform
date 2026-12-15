"""服务间内部调用：统一携带内部凭证与 trace id。"""
import httpx

from . import config
from .errors import ApiError
from .response import current_trace_id

_client = httpx.Client(timeout=15.0, trust_env=False)


def _headers(extra=None):
    headers = {
        "x-internal-token": config.internal_token(),
        "x-trace-id": current_trace_id() or "trace_internal",
    }
    if extra:
        headers.update({k: v for k, v in extra.items() if v is not None})
    return headers


def get(url: str, extra_headers=None):
    try:
        resp = _client.get(url, headers=_headers(extra_headers))
    except Exception as exc:
        raise ApiError.upstream(f"下游服务不可用：{exc}")
    if resp.status_code >= 400:
        raise ApiError.upstream(f"下游服务返回 {resp.status_code}")
    return resp.json().get("data", resp.json())


def get_soft(url: str, default=None, extra_headers=None):
    try:
        return get(url, extra_headers)
    except ApiError:
        return default


def post(url: str, body, extra_headers=None):
    try:
        resp = _client.post(url, json=body, headers=_headers(extra_headers))
    except Exception as exc:
        raise ApiError.upstream(f"下游服务不可用：{exc}")
    if resp.status_code >= 400:
        raise ApiError.upstream(f"下游服务返回 {resp.status_code}: {resp.text[:300]}")
    return resp.json().get("data", resp.json())


def post_silent(url: str, body, extra_headers=None):
    try:
        _client.post(url, json=body, headers=_headers(extra_headers))
    except Exception:
        pass


def service(name: str, path: str) -> str:
    return config.service_url(name) + path
