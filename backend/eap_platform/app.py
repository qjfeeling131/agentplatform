"""微服务应用工厂：统一中间件、异常映射、健康检查与生命周期。"""
import traceback
from contextlib import asynccontextmanager

from fastapi import FastAPI, Request
from fastapi.exceptions import RequestValidationError
from fastapi.middleware.cors import CORSMiddleware
from fastapi.responses import JSONResponse

from .errors import ApiError
from .metrics import MetricsMiddleware, metrics_response
from .outbox import OutboxWorker
from .response import TraceMiddleware
from .tools import now_iso


def create_app(service_name: str, db, seed=None, outbox: bool = False):
    worker = None

    @asynccontextmanager
    async def lifespan(app: FastAPI):
        nonlocal worker
        db.init()
        if seed is not None:
            seed()
        if outbox:
            worker = OutboxWorker(db, service_name)
            worker.start()
        try:
            yield
        finally:
            if worker is not None:
                worker.stop()
            db.close()

    app = FastAPI(
        title=f"EAP {service_name} service",
        version="1.0.0",
        lifespan=lifespan,
        docs_url="/docs",
        redoc_url=None,
    )
    app.add_middleware(TraceMiddleware)
    app.add_middleware(MetricsMiddleware, service_name=service_name)
    app.add_middleware(
        CORSMiddleware,
        allow_origins=["*"],
        allow_credentials=True,
        allow_methods=["*"],
        allow_headers=["*"],
        expose_headers=["x-trace-id"],
    )
    app.state.db = db

    @app.get("/health")
    def health():
        db.ping()
        return {"status": "ok", "service": service_name, "time": now_iso()}

    @app.get("/metrics", include_in_schema=False)
    def metrics():
        return metrics_response()

    @app.exception_handler(ApiError)
    async def api_error_handler(request: Request, exc: ApiError):
        return JSONResponse(
            {
                "code": exc.code,
                "message": exc.message,
                "data": None,
                "trace_id": getattr(request.state, "trace_id", ""),
            },
            status_code=exc.status,
        )

    @app.exception_handler(RequestValidationError)
    async def validation_handler(request: Request, exc: RequestValidationError):
        return JSONResponse(
            {
                "code": "VALIDATION_001",
                "message": "请求参数不合法",
                "data": {"errors": exc.errors()},
                "trace_id": getattr(request.state, "trace_id", ""),
            },
            status_code=400,
        )

    @app.exception_handler(Exception)
    async def unhandled_handler(request: Request, exc: Exception):
        traceback.print_exc()
        return JSONResponse(
            {
                "code": "SYSTEM_001",
                "message": "Internal server error",
                "data": None,
                "trace_id": getattr(request.state, "trace_id", ""),
            },
            status_code=500,
        )

    return app
