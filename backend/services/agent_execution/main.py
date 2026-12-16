"""AEP Agent Execution Platform：统一执行入口、双引擎路由、SSE 与执行生命周期。"""
import atexit
import json
import os
import sys
import threading
import time
from concurrent.futures import ThreadPoolExecutor
from datetime import datetime

sys.path.insert(0, os.path.dirname(os.path.dirname(os.path.dirname(os.path.abspath(__file__)))))

from fastapi import Body, Depends, Request
from fastapi.responses import StreamingResponse

from eap_platform import (ApiError, PgDb, client, current_auth, new_id, ok, page_result, paging,
                          require, require_internal)
from eap_platform.app import create_app
from eap_platform.audit import record_audit
from eap_platform.outbox import enqueue
from eap_platform.response import current_trace_id
from eap_platform.tools import now_iso, utcnow

db = PgDb("agent-execution")
ADAPTER_SERVICE = {"DSH": "dsh-adapter", "LANGGRAPH": "langgraph-adapter"}
# 有界监控线程池：避免每个执行创建独立线程，线程数可通过环境变量调整。
MONITOR_WORKERS = max(1, int(os.getenv("EAP_EXECUTION_MONITOR_WORKERS", "8")))
_monitor_pool = ThreadPoolExecutor(max_workers=MONITOR_WORKERS, thread_name_prefix="aep-monitor")
_STOP_MONITORS = threading.Event()
atexit.register(_STOP_MONITORS.set)


def seed():
    with db.session(system=True) as s:
        s.execute("SELECT 1")


app = create_app("agent-execution", db, seed=seed, outbox=True)


def _dt(value):
    if not value:
        return None
    if isinstance(value, datetime):
        return value
    try:
        return datetime.fromisoformat(str(value).replace("Z", "+00:00"))
    except ValueError:
        return None


def task_json(row: dict) -> dict:
    return {
        "execution_id": str(row["id"]),
        "tenant_id": str(row["tenant_id"]),
        "agent_id": str(row["agent_id"]),
        "agent_version_id": str(row["agent_version_id"]),
        "engine_type": row["engine_type"],
        "engine_execution_id": row["engine_execution_id"],
        "user_id": str(row["user_id"]) if row["user_id"] else None,
        "session_id": row["session_id"],
        "trace_id": row["trace_id"],
        "input": row["input"],
        "status": row["execution_status"],
        "result": row["result"],
        "error_code": row["error_code"],
        "error_message": row["error_message"],
        "started_at": row["started_at"].isoformat() if row["started_at"] else None,
        "finished_at": row["finished_at"].isoformat() if row["finished_at"] else None,
        "duration_ms": row["duration_ms"],
        "created_at": row["created_at"].isoformat() if row["created_at"] else None,
    }


def event_json(row: dict) -> dict:
    return {
        "event_id": str(row["id"]),
        "execution_id": str(row["execution_id"]),
        "seq": row["seq"],
        "event_type": row["event_type"],
        "payload": row["payload"],
        "created_at": row["created_at"].isoformat() if row["created_at"] else None,
    }


def _insert_event(s, task_id: str, tenant_id: str, event: dict):
    s.execute(
        """INSERT INTO execution_event(id, tenant_id, execution_id, seq, event_type, payload)
           VALUES (%s, %s, %s, %s, %s, %s::jsonb)
           ON CONFLICT (execution_id, seq) DO NOTHING""",
        (new_id(), tenant_id, task_id, int(event.get("seq", 0)),
         event.get("event_type"), json.dumps(event.get("payload") or {}, ensure_ascii=False, default=str)),
    )


def _monitor(task_id: str, adapter_url: str, engine_execution_id: str, trace_id: str):
    """后台轮询引擎执行状态，落库并上报 AgentOps。"""
    final = None
    processed_seq = 0
    deadline = time.time() + float(os.getenv("EAP_EXECUTION_MAX_SECONDS", "3600"))
    while True:
        if _STOP_MONITORS.is_set():
            return
        if time.time() > deadline:
            final = {"status": "FAILED", "error": "执行超时", "started_at": None, "finished_at": None}
            break
        try:
            detail = client.get(f"{adapter_url}/internal/executions/{engine_execution_id}")
            events = client.get(f"{adapter_url}/internal/executions/{engine_execution_id}/events?after={processed_seq}")
        except ApiError:
            time.sleep(1)
            continue
        new_events = events.get("events") or []
        if new_events:
            with db.session(system=True) as s:
                task = s.fetch_one("SELECT * FROM execution_task WHERE id=%s", (task_id,))
                for event in new_events:
                    _insert_event(s, task_id, str(task["tenant_id"]), event)
                processed_seq = new_events[-1]["seq"]
        if detail.get("status") in ("SUCCEEDED", "FAILED", "CANCELLED"):
            final = detail
            break
        time.sleep(0.2)

    with db.session(system=True) as s:
        task = s.fetch_one("SELECT * FROM execution_task WHERE id=%s", (task_id,))
        result_payload = client.get_soft(
            f"{adapter_url}/internal/executions/{engine_execution_id}/result", {}
        ) or {}
        remaining = client.get_soft(
            f"{adapter_url}/internal/executions/{engine_execution_id}/events?after={processed_seq}",
            {"events": []},
        ).get("events") or []
        for event in remaining:
            _insert_event(s, task_id, str(task["tenant_id"]), event)
        started = _dt(final.get("started_at")) or task["started_at"]
        finished = _dt(final.get("finished_at")) or utcnow()
        duration_ms = int((finished - started).total_seconds() * 1000) if started else None
        status = final.get("status")
        s.execute(
            """UPDATE execution_task
               SET execution_status=%s, result=%s::jsonb, error_code=%s, error_message=%s,
                   started_at=%s, finished_at=%s, duration_ms=%s
               WHERE id=%s""",
            (status, json.dumps(result_payload.get("result"), ensure_ascii=False) if result_payload.get("result") else None,
             "ENGINE_FAILED" if status == "FAILED" else None,
             final.get("error"), started, finished, duration_ms, task_id),
        )
        record_audit(s, {"tenant_id": str(task["tenant_id"]), "user_id": str(task["user_id"]) if task["user_id"] else None,
                         "username": "aep"}, f"execution.{status.lower()}", "execution_task", task_id,
                     after={"status": status, "duration_ms": duration_ms})
        enqueue(s, "execution", task_id, str(task["tenant_id"]), "execution.completed", {
            "execution_id": task_id, "agent_id": str(task["agent_id"]),
            "agent_version_id": str(task["agent_version_id"]), "engine_type": task["engine_type"],
            "status": status, "trace_id": trace_id, "duration_ms": duration_ms,
        })
    client.post_silent(client.service("agentops", "/internal/executions/report"), {
        "execution_id": task_id,
        "tenant_id": str(task["tenant_id"]),
        "agent_id": str(task["agent_id"]),
        "agent_version_id": str(task["agent_version_id"]),
        "engine_type": task["engine_type"],
        "user_id": str(task["user_id"]) if task["user_id"] else None,
        "session_id": task["session_id"],
        "trace_id": trace_id,
        "status": status,
        "started_at": final.get("started_at"),
        "finished_at": final.get("finished_at"),
        "duration_ms": duration_ms,
        "error_code": "ENGINE_FAILED" if status == "FAILED" else None,
        "usage": result_payload.get("usage") or {},
        "result": result_payload.get("result"),
    })


@app.post("/api/v1/agent-execution/executions")
def create_execution(request: Request, payload: dict = Body(default=None),
                     ctx: dict = Depends(require("execution:invoke"))):
    payload = payload or {}
    agent_id = payload.get("agent_id")
    if not agent_id:
        raise ApiError.bad("agent_id 必填")
    input_payload = payload.get("input") or {"message": payload.get("message") or ""}
    route = client.post(
        client.service("release-manager", "/internal/routing/resolve"),
        {"agent_id": agent_id, "tenant_id": ctx["tenant_id"], "user_id": ctx["user_id"]},
        {"x-tenant-id": ctx["tenant_id"]},
    )
    engine = route.get("engine_type") or "DSH"
    adapter_service = ADAPTER_SERVICE.get(engine)
    if not adapter_service:
        raise ApiError.bad(f"引擎 {engine} 尚未接入 Adapter")
    version = client.get(
        client.service("agent-registry",
                       f"/internal/agents/{agent_id}/versions/{route['agent_version_id']}"),
        {"x-tenant-id": ctx["tenant_id"]},
    )
    task_id = new_id()
    trace_id = getattr(request.state, "trace_id", "") or current_trace_id()
    with db.session(tenant_id=ctx["tenant_id"]) as s:
        s.execute(
            """INSERT INTO execution_task
                   (id, tenant_id, agent_id, agent_version_id, engine_type, user_id, session_id,
                    trace_id, input, execution_status)
               VALUES (%s, %s, %s, %s, %s, %s, %s, %s, %s::jsonb, 'PENDING')""",
            (task_id, ctx["tenant_id"], agent_id, route["agent_version_id"], engine,
             ctx["user_id"], payload.get("session_id"), trace_id,
             json.dumps(input_payload, ensure_ascii=False)),
        )
        record_audit(s, ctx, "execution.create", "execution_task", task_id,
                     after={"agent_id": agent_id, "engine": engine,
                            "matched_rule": route.get("matched_rule")})
    adapter_url = client.service(adapter_service, "")
    created = client.post(f"{adapter_url}/internal/executions", {
        "execution_id": task_id,
        "tenant_id": ctx["tenant_id"],
        "agent_id": agent_id,
        "agent_version_id": route["agent_version_id"],
        "user_id": ctx["user_id"],
        "session_id": payload.get("session_id"),
        "trace_id": trace_id,
        "definition": version.get("definition") or {},
        "input": input_payload,
        "config": payload.get("config") or {},
    })
    engine_execution_id = created["execution_id"]
    with db.session(tenant_id=ctx["tenant_id"]) as s:
        s.execute(
            "UPDATE execution_task SET engine_execution_id=%s, execution_status='QUEUED' WHERE id=%s",
            (engine_execution_id, task_id),
        )
    client.post(f"{adapter_url}/internal/executions/{engine_execution_id}/start", {})
    _monitor_pool.submit(_monitor, task_id, adapter_url, engine_execution_id, trace_id)
    with db.session(tenant_id=ctx["tenant_id"]) as s:
        row = s.fetch_one("SELECT * FROM execution_task WHERE id=%s", (task_id,))
    return ok(request, {**task_json(row), "routing": route})


@app.get("/api/v1/agent-execution/executions")
def list_executions(request: Request, page: int = 1, page_size: int = 20, agent_id: str = "",
                    status: str = "", ctx: dict = Depends(require("execution:read"))):
    page, page_size, offset = paging(page, page_size)
    clause = "tenant_id=%s"
    args = [ctx["tenant_id"]]
    if agent_id:
        clause += " AND agent_id=%s"
        args.append(agent_id)
    if status:
        clause += " AND execution_status=%s"
        args.append(status.upper())
    with db.session(tenant_id=ctx["tenant_id"]) as s:
        total = s.scalar(f"SELECT COUNT(1) FROM execution_task WHERE {clause}", tuple(args))
        rows = s.fetch_all(
            f"SELECT * FROM execution_task WHERE {clause} ORDER BY created_at DESC LIMIT %s OFFSET %s",
            tuple(args + [page_size, offset]),
        )
    return page_result(request, [task_json(r) for r in rows], total, page, page_size)


@app.get("/api/v1/agent-execution/executions/{execution_id}")
def get_execution(execution_id: str, request: Request,
                  ctx: dict = Depends(require("execution:read"))):
    with db.session(tenant_id=ctx["tenant_id"]) as s:
        row = s.fetch_one("SELECT * FROM execution_task WHERE id=%s", (execution_id,))
        if not row:
            raise ApiError.not_found("执行任务不存在")
        events = s.fetch_all(
            "SELECT * FROM execution_event WHERE execution_id=%s ORDER BY seq", (execution_id,)
        )
    return ok(request, {**task_json(row), "events": [event_json(e) for e in events]})


@app.get("/api/v1/agent-execution/executions/{execution_id}/result")
def get_result(execution_id: str, request: Request,
               ctx: dict = Depends(require("execution:read"))):
    with db.session(tenant_id=ctx["tenant_id"]) as s:
        row = s.fetch_one("SELECT * FROM execution_task WHERE id=%s", (execution_id,))
    if not row:
        raise ApiError.not_found("执行任务不存在")
    return ok(request, {"execution_id": execution_id, "status": row["execution_status"],
                        "result": row["result"], "error": row["error_message"]})


@app.get("/api/v1/agent-execution/executions/{execution_id}/events")
def get_events(execution_id: str, request: Request, after: int = 0,
               ctx: dict = Depends(require("execution:read"))):
    with db.session(tenant_id=ctx["tenant_id"]) as s:
        rows = s.fetch_all(
            "SELECT * FROM execution_event WHERE execution_id=%s AND seq>%s ORDER BY seq",
            (execution_id, int(after)),
        )
    return ok(request, {"events": [event_json(r) for r in rows]})


@app.get("/api/v1/agent-execution/executions/{execution_id}/stream")
async def stream_execution(execution_id: str, after: int = 0,
                           ctx: dict = Depends(require("execution:read"))):
    async def generator():
        cursor = int(after)
        idle = 0.0
        while True:
            with db.session(tenant_id=ctx["tenant_id"]) as s:
                task = s.fetch_one("SELECT execution_status FROM execution_task WHERE id=%s",
                                   (execution_id,))
                events = s.fetch_all(
                    "SELECT * FROM execution_event WHERE execution_id=%s AND seq>%s ORDER BY seq",
                    (execution_id, cursor),
                )
            for event in events:
                cursor = event["seq"]
                payload = {"event_id": str(event["id"]), "execution_id": execution_id,
                           "seq": event["seq"], "event_type": event["event_type"],
                           "payload": event["payload"],
                           "timestamp": event["created_at"].isoformat() if event["created_at"] else ""}
                yield f"id: {event['seq']}\nevent: {event['event_type']}\ndata: {json.dumps(payload, ensure_ascii=False, default=str)}\n\n"
            if task and task["execution_status"] in ("SUCCEEDED", "FAILED", "CANCELLED") and not events:
                yield f"event: STREAM_CLOSED\ndata: {json.dumps({'status': task['execution_status']})}\n\n"
                return
            idle += 0.2
            if idle > 180:
                return
            import asyncio
            await asyncio.sleep(0.2)

    return StreamingResponse(generator(), media_type="text/event-stream",
                             headers={"Cache-Control": "no-cache", "X-Accel-Buffering": "no"})


@app.post("/api/v1/agent-execution/executions/{execution_id}/cancel")
def cancel_execution(execution_id: str, request: Request,
                     ctx: dict = Depends(require("execution:invoke"))):
    with db.session(tenant_id=ctx["tenant_id"]) as s:
        row = s.fetch_one("SELECT * FROM execution_task WHERE id=%s", (execution_id,))
        if not row:
            raise ApiError.not_found("执行任务不存在")
        if row["execution_status"] in ("SUCCEEDED", "FAILED", "CANCELLED"):
            raise ApiError.conflict("执行已结束，无法取消")
        s.execute("UPDATE execution_task SET execution_status='CANCELLED', finished_at=NOW() WHERE id=%s",
                  (execution_id,))
        record_audit(s, ctx, "execution.cancel", "execution_task", execution_id)
    if row["engine_execution_id"]:
        adapter_url = client.service(ADAPTER_SERVICE.get(row["engine_type"], "dsh-adapter"))
        client.post_silent(f"{adapter_url}/internal/executions/{row['engine_execution_id']}/cancel", {})
    return ok(request, {"execution_id": execution_id, "status": "CANCELLED"})


@app.get("/api/v1/agent-execution/engines")
def engine_status(request: Request, ctx: dict = Depends(require("execution:read"))):
    engines = []
    for name, service_name in ADAPTER_SERVICE.items():
        info = client.get_soft(client.service(service_name, "/internal/engines/info"), None)
        engines.append({"engine": name, "adapter": service_name,
                        "available": bool(info), "info": info})
    return ok(request, engines)


@app.get("/api/v1/agent-execution/stats")
def execution_stats(request: Request, ctx: dict = Depends(require("execution:read"))):
    with db.session(tenant_id=ctx["tenant_id"]) as s:
        rows = s.fetch_all(
            """SELECT execution_status, engine_type, COUNT(1) AS total, AVG(duration_ms) AS avg_duration
               FROM execution_task WHERE tenant_id=%s GROUP BY execution_status, engine_type""",
            (ctx["tenant_id"],),
        )
    return ok(request, [{
        "status": r["execution_status"], "engine": r["engine_type"], "total": int(r["total"]),
        "avg_duration_ms": float(r["avg_duration"]) if r["avg_duration"] else 0,
    } for r in rows])


@app.get("/internal/executions/{execution_id}/task")
def internal_task(execution_id: str, request: Request, _: bool = Depends(require_internal)):
    with db.session(system=True) as s:
        row = s.fetch_one("SELECT * FROM execution_task WHERE id=%s", (execution_id,))
    if not row:
        raise ApiError.not_found("执行任务不存在")
    return ok(request, task_json(row))
