"""AEP Agent Execution Platform：统一执行入口、双引擎路由、SSE 与执行生命周期。"""
import json
import os
import queue
import sys
import threading
import time
import traceback
from datetime import datetime, timedelta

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

MONITOR_WORKERS = int(os.getenv("EAP_MONITOR_WORKERS", "16"))
MONITOR_QUEUE_SIZE = int(os.getenv("EAP_MONITOR_QUEUE_SIZE", "256"))
EXECUTION_TIMEOUT_SECONDS = int(os.getenv("EAP_EXECUTION_TIMEOUT_SECONDS", "300"))
ADAPTER_RETRY_ATTEMPTS = int(os.getenv("EAP_ADAPTER_RETRY_ATTEMPTS", "3"))


class BoundedMonitorExecutor:
    """固定 worker + 有界队列的执行监控池，替代“每执行一个裸线程”，防止资源耗尽。"""

    def __init__(self, workers: int, queue_size: int):
        self._workers = max(1, workers)
        self._queue = queue.Queue(maxsize=max(1, queue_size))
        self._started = False
        self._lock = threading.Lock()

    def start(self):
        with self._lock:
            if self._started:
                return
            self._started = True
            for index in range(self._workers):
                threading.Thread(target=self._loop, daemon=True,
                                 name=f"aep-monitor-{index}").start()

    def _loop(self):
        while True:
            fn, args = self._queue.get()
            try:
                fn(*args)
            except Exception:
                traceback.print_exc()
            finally:
                self._queue.task_done()

    def submit(self, fn, *args):
        try:
            self._queue.put_nowait((fn, args))
        except queue.Full:
            raise ApiError("UPSTREAM_001", "执行监控队列已满，请稍后重试", status=503)


monitor_executor = BoundedMonitorExecutor(MONITOR_WORKERS, MONITOR_QUEUE_SIZE)


def post_with_retry(url: str, body: dict, attempts: int = ADAPTER_RETRY_ATTEMPTS):
    """适配器调用的有限重试：create 使用固定 execution_id、start 幂等，重复调用安全。"""
    delay = 0.2
    for attempt in range(1, attempts + 1):
        try:
            return client.post(url, body)
        except ApiError:
            if attempt >= attempts:
                raise
            time.sleep(delay)
            delay *= 2


def seed():
    # 启动有界监控线程池，并恢复服务重启前未完成的执行。
    monitor_executor.start()
    recover_unfinished()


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


def _monitor(task_id, adapter_url, engine_execution_id, trace_id, deadline):
    """后台轮询引擎执行状态，落库并上报 AgentOps；带执行超时与轮询错误退避。"""
    final = None
    processed_seq = 0
    errors = 0
    while True:
        if utcnow() >= deadline:
            _timeout_execution(task_id, adapter_url, engine_execution_id, trace_id)
            return
        try:
            detail = client.get(f"{adapter_url}/internal/executions/{engine_execution_id}")
            events = client.get(f"{adapter_url}/internal/executions/{engine_execution_id}/events?after={processed_seq}")
            errors = 0
        except ApiError:
            errors += 1
            time.sleep(min(0.2 * (2 ** min(errors, 4)), 5.0))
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
    _finalize_execution(task_id, adapter_url, engine_execution_id, trace_id, final, processed_seq)


def _timeout_execution(task_id, adapter_url, engine_execution_id, trace_id):
    """执行超时：取消引擎侧执行，标记 FAILED/TIMEOUT 并上报，保证状态可收敛。"""
    client.post_silent(f"{adapter_url}/internal/executions/{engine_execution_id}/cancel", {})
    finished = utcnow()
    with db.session(system=True) as s:
        task = s.fetch_one("SELECT * FROM execution_task WHERE id=%s", (task_id,))
        if not task or task["execution_status"] in ("SUCCEEDED", "FAILED", "CANCELLED"):
            return
        started = task["started_at"] or task["created_at"]
        duration_ms = int((finished - started).total_seconds() * 1000) if started else None
        message = f"执行超过 {EXECUTION_TIMEOUT_SECONDS} 秒未结束，已超时取消"
        s.execute(
            """UPDATE execution_task
               SET execution_status='FAILED', error_code='TIMEOUT', error_message=%s,
                   finished_at=%s, duration_ms=%s WHERE id=%s""",
            (message, finished, duration_ms, task_id),
        )
        record_audit(s, {"tenant_id": str(task["tenant_id"]),
                         "user_id": str(task["user_id"]) if task["user_id"] else None,
                         "username": "aep"}, "execution.failed", "execution_task", task_id,
                     after={"status": "FAILED", "error_code": "TIMEOUT", "duration_ms": duration_ms})
        enqueue(s, "execution", task_id, str(task["tenant_id"]), "execution.completed", {
            "execution_id": task_id, "agent_id": str(task["agent_id"]),
            "agent_version_id": str(task["agent_version_id"]), "engine_type": task["engine_type"],
            "status": "FAILED", "trace_id": trace_id, "duration_ms": duration_ms,
        })
    client.post_silent(client.service("agentops", "/internal/executions/report"), {
        "execution_id": task_id, "tenant_id": str(task["tenant_id"]), "agent_id": str(task["agent_id"]),
        "agent_version_id": str(task["agent_version_id"]), "engine_type": task["engine_type"],
        "user_id": str(task["user_id"]) if task["user_id"] else None,
        "session_id": task["session_id"], "trace_id": trace_id, "status": "FAILED",
        "finished_at": finished.isoformat(), "duration_ms": duration_ms,
        "error_code": "TIMEOUT", "usage": {}, "result": None,
    })


def recover_unfinished():
    """服务重启后恢复未完成执行的监控；创建中断（无引擎执行ID）的直接标记失败。"""
    try:
        with db.session(system=True) as s:
            rows = s.fetch_all(
                "SELECT * FROM execution_task WHERE execution_status IN ('PENDING','QUEUED','RUNNING')")
    except Exception:
        traceback.print_exc()
        return
    for row in rows:
        task_id = str(row["id"])
        engine_execution_id = row["engine_execution_id"]
        if not engine_execution_id:
            with db.session(system=True) as s:
                s.execute(
                    """UPDATE execution_task SET execution_status='FAILED', error_code='INTERRUPTED',
                       error_message='服务重启导致执行中断', finished_at=NOW() WHERE id=%s""",
                    (task_id,),
                )
            continue
        adapter_url = client.service(ADAPTER_SERVICE.get(row["engine_type"], "dsh-adapter"), "")
        deadline = (row["created_at"] or utcnow()) + timedelta(seconds=EXECUTION_TIMEOUT_SECONDS)
        try:
            monitor_executor.submit(_monitor, task_id, adapter_url, engine_execution_id,
                                    row["trace_id"], deadline)
        except ApiError:
            # 队列满时停止提交，剩余执行留待人工介入处理。
            break


def _finalize_execution(task_id, adapter_url, engine_execution_id, trace_id, final, processed_seq):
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
    created = post_with_retry(f"{adapter_url}/internal/executions", {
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
    post_with_retry(f"{adapter_url}/internal/executions/{engine_execution_id}/start", {})
    deadline = utcnow() + timedelta(seconds=EXECUTION_TIMEOUT_SECONDS)
    try:
        monitor_executor.submit(_monitor, task_id, adapter_url, engine_execution_id, trace_id, deadline)
    except ApiError:
        # 监控资源不足时取消引擎执行并标记失败，避免执行无人跟踪。
        client.post_silent(f"{adapter_url}/internal/executions/{engine_execution_id}/cancel", {})
        with db.session(tenant_id=ctx["tenant_id"]) as s:
            s.execute(
                """UPDATE execution_task SET execution_status='FAILED', error_code='OVERLOADED',
                   error_message='执行监控资源不足，已拒绝执行', finished_at=NOW() WHERE id=%s""",
                (task_id,),
            )
        raise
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
