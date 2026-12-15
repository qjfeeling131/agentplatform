"""统一响应结构、trace 透传与请求 ID。"""
import contextvars
import uuid

from starlette.middleware.base import BaseHTTPMiddleware

trace_id_var = contextvars.ContextVar("eap_trace_id", default="")


def current_trace_id() -> str:
    return trace_id_var.get() or ""


def ok(request, data):
    tid = getattr(request.state, "trace_id", "") or current_trace_id()
    return {
        "code": "SUCCESS",
        "message": "success",
        "data": data,
        "trace_id": tid,
    }


def page_result(request, items, total, page, page_size):
    return ok(request, {
        "items": items,
        "total": total,
        "page": page,
        "page_size": page_size,
    })


class TraceMiddleware(BaseHTTPMiddleware):
    """建立 trace_id 并贯穿请求；优先使用上游透传的 trace id。"""

    async def dispatch(self, request, call_next):
        incoming = (
            request.headers.get("x-trace-id")
            or request.headers.get("traceparent")
            or ("trace_" + uuid.uuid4().hex[:16])
        )
        request.state.trace_id = incoming
        token = trace_id_var.set(incoming)
        try:
            response = await call_next(request)
            response.headers["x-trace-id"] = incoming
            return response
        finally:
            trace_id_var.reset(token)
