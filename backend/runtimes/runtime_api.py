"""统一 Runtime HTTP 协议：DSH 与 LangGraph Adapter 共用。"""
import asyncio
import json

from fastapi import Body, Depends, FastAPI, Request
from fastapi.responses import StreamingResponse

from eap_platform import ApiError, create_app
from eap_platform.auth import require_internal
from eap_platform.errors import HTTP_STATUS
from eap_platform.response import TraceMiddleware, ok
from runtimes.runtime_common import RuntimeAdapter


class NoopDb:
    def init(self):
        pass

    def ping(self):
        return True

    def close(self):
        pass


def build_adapter_app(service_name: str, adapter: RuntimeAdapter):
    app = create_app(service_name, NoopDb(), seed=None, outbox=False)

    def record_or_404(execution_id):
        try:
            return adapter.get(execution_id)
        except KeyError:
            raise ApiError.not_found("执行任务不存在")

    @app.get("/internal/engines/info")
    def engine_info(request: Request, _: bool = Depends(require_internal)):
        return ok(request, {"engine": adapter.engine, "version": adapter.version,
                            "protocol": "EAP-RUNTIME-1.0", "health": adapter.health})

    @app.post("/internal/executions")
    def create_execution(request: Request, payload: dict = Body(default=None),
                         _: bool = Depends(require_internal)):
        return ok(request, adapter.create(payload or {}).snapshot())

    @app.post("/internal/executions/{execution_id}/start")
    def start_execution(execution_id: str, request: Request, _: bool = Depends(require_internal)):
        return ok(request, adapter.start(record_or_404(execution_id).id).snapshot())

    @app.get("/internal/executions/{execution_id}")
    def get_execution(execution_id: str, request: Request, _: bool = Depends(require_internal)):
        return ok(request, record_or_404(execution_id).snapshot())

    @app.get("/internal/executions/{execution_id}/result")
    def get_result(execution_id: str, request: Request, _: bool = Depends(require_internal)):
        record = record_or_404(execution_id)
        return ok(request, {"execution_id": record.id, "status": record.status,
                            "result": record.result, "usage": record.usage, "error": record.error})

    @app.get("/internal/executions/{execution_id}/events")
    def get_events(execution_id: str, request: Request, after: int = 0,
                   _: bool = Depends(require_internal)):
        record = record_or_404(execution_id)
        events = [e for e in record.events if e["seq"] > int(after)]
        return ok(request, {"events": events, "status": record.status})

    @app.post("/internal/executions/{execution_id}/cancel")
    def cancel_execution(execution_id: str, request: Request, _: bool = Depends(require_internal)):
        return ok(request, adapter.cancel(record_or_404(execution_id).id).snapshot())

    @app.get("/internal/executions/{execution_id}/stream")
    async def stream_execution(execution_id: str, after: int = 0,
                               _: bool = Depends(require_internal)):
        record = record_or_404(execution_id)

        async def generator():
            cursor = int(after)
            idle = 0.0
            while True:
                record.refresh()
                events = [e for e in record.events if e["seq"] > cursor]
                for event in events:
                    cursor = event["seq"]
                    yield f"id: {event['seq']}\nevent: {event['event_type']}\ndata: {json.dumps(event, ensure_ascii=False)}\n\n"
                if record.status in ("SUCCEEDED", "FAILED", "CANCELLED") and not events:
                    yield f"event: STREAM_CLOSED\ndata: {json.dumps({'status': record.status})}\n\n"
                    return
                idle += 0.1
                if idle > 120:
                    return
                await asyncio.sleep(0.1)

        return StreamingResponse(generator(), media_type="text/event-stream",
                                 headers={"Cache-Control": "no-cache", "X-Accel-Buffering": "no"})

    return app
