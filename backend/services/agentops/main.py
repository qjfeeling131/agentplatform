"""AgentOps：执行监控、质量分析、Token 用量与成本核算、事件归档。"""
import json
import os
import random
import sys

sys.path.insert(0, os.path.dirname(os.path.dirname(os.path.dirname(os.path.abspath(__file__)))))

from fastapi import Body, Depends, Request

from eap_platform import (ApiError, PgDb, current_auth, new_id, ok, page_result, paging,
                          require, require_internal, stable_uuid)
from eap_platform.app import create_app

db = PgDb("agentops")

TENANT_ID = stable_uuid("tenant", "xingchi")
PRICING = {
    "deepseek-chat": (0.00014, 0.00028),
    "qwen-max": (0.0016, 0.0064),
    "gpt-4o": (0.005, 0.015),
}
SEED_AGENTS = [
    ("customer_service", "智能客服 Agent", "DSH", "1.0.0"),
    ("ticket_assistant", "售后工单助手", "LANGGRAPH", "1.0.0"),
    ("knowledge_assistant", "知识问答助手", "DSH", "0.9.0"),
]


def estimate_cost(model: str, prompt_tokens: int, completion_tokens: int) -> float:
    prompt_price, completion_price = PRICING.get(model, (0.0005, 0.0015))
    return round(prompt_tokens / 1000 * prompt_price + completion_tokens / 1000 * completion_price, 8)


def _ensure_event_partitions(s):
    from datetime import date
    today = date.today().replace(day=1)
    year, month = today.year, today.month
    for _ in range(3):
        start = date(year, month, 1)
        end_year, end_month = (year + 1, 1) if month == 12 else (year, month + 1)
        end = date(end_year, end_month, 1)
        name = f"agent_event_{start.strftime('%Y%m')}"
        s.execute(
            f"""CREATE TABLE IF NOT EXISTS {name} PARTITION OF agent_event
                FOR VALUES FROM ('{start.isoformat()}') TO ('{end.isoformat()}')"""
        )
        year, month = end_year, end_month


def seed():
    with db.session(system=True) as s:
        _ensure_event_partitions(s)
        if os.getenv("EAP_SEED_DEMO_DATA", "0").lower() not in ("1", "true", "yes", "on"):
            return
        if s.scalar("SELECT COUNT(1) FROM agent_execution") > 0:
            return
        rng = random.Random(42)
        for day in range(29, -1, -1):
            for _ in range(rng.randint(2, 5)):
                code, name, engine, version = rng.choice(SEED_AGENTS)
                agent_id = stable_uuid("agent", code)
                version_id = stable_uuid("agent-version", code, version)
                model = "qwen-max" if engine == "LANGGRAPH" else "deepseek-chat"
                status = "FAILED" if rng.random() < 0.08 else "SUCCEEDED"
                duration = rng.randint(900, 6200)
                execution_id = new_id()
                s.execute(
                    """INSERT INTO agent_execution
                           (id, tenant_id, agent_id, agent_version_id, engine_type, user_id, trace_id,
                            execution_status, started_at, finished_at, duration_ms, error_code, created_at)
                       VALUES (%s, %s, %s, %s, %s, %s, %s, %s,
                               NOW() - (%s || ' days')::interval - (%s || ' minutes')::interval,
                               NOW() - (%s || ' days')::interval - (%s || ' minutes')::interval + (%s || ' milliseconds')::interval,
                               %s, %s, NOW() - (%s || ' days')::interval - (%s || ' minutes')::interval)""",
                    (execution_id, TENANT_ID, agent_id, version_id, engine,
                     stable_uuid("user", rng.choice(["user", "pm", "dev", "qa"])),
                     "trace_" + execution_id[:12], status, day, rng.randint(0, 600),
                     day, rng.randint(0, 600), duration, duration,
                     "ENGINE_FAILED" if status == "FAILED" else None,
                     day, rng.randint(0, 600)),
                )
                prompt_tokens = rng.randint(400, 1600)
                completion_tokens = rng.randint(120, 700)
                s.execute(
                    """INSERT INTO agent_usage_record
                           (id, tenant_id, execution_id, model_provider, model_name, prompt_tokens,
                            completion_tokens, total_tokens, estimated_cost, created_at)
                       VALUES (%s, %s, %s, %s, %s, %s, %s, %s, %s,
                               NOW() - (%s || ' days')::interval)""",
                    (new_id(), TENANT_ID, execution_id,
                     "dashscope" if engine == "LANGGRAPH" else "deepseek", model,
                     prompt_tokens, completion_tokens, prompt_tokens + completion_tokens,
                     estimate_cost(model, prompt_tokens, completion_tokens), day),
                )
                s.execute(
                    """INSERT INTO agent_event
                           (id, tenant_id, execution_id, event_type, event_payload, trace_id, created_at)
                       VALUES (%s, %s, %s, 'TOKEN_USAGE', %s::jsonb, %s, NOW() - (%s || ' days')::interval)""",
                    (new_id(), TENANT_ID, execution_id,
                     json.dumps({"prompt_tokens": prompt_tokens, "completion_tokens": completion_tokens,
                                 "model": model}), "trace_" + execution_id[:12], day),
                )


app = create_app("agentops", db, seed=seed, outbox=True)


def execution_json(row: dict) -> dict:
    return {
        "execution_id": str(row["id"]),
        "tenant_id": str(row["tenant_id"]),
        "agent_id": str(row["agent_id"]),
        "agent_version_id": str(row["agent_version_id"]),
        "engine_type": row["engine_type"],
        "user_id": str(row["user_id"]) if row["user_id"] else None,
        "session_id": row["session_id"],
        "trace_id": row["trace_id"],
        "status": row["execution_status"],
        "started_at": row["started_at"].isoformat() if row["started_at"] else None,
        "finished_at": row["finished_at"].isoformat() if row["finished_at"] else None,
        "duration_ms": row["duration_ms"],
        "error_code": row["error_code"],
        "created_at": row["created_at"].isoformat() if row["created_at"] else None,
    }


@app.post("/internal/executions/report")
def ingest_execution(request: Request, payload: dict = Body(default=None),
                     x_tenant_id: str = "", _: bool = Depends(require_internal)):
    payload = payload or {}
    tenant_id = payload.get("tenant_id") or x_tenant_id
    if not tenant_id:
        raise ApiError.tenant_missing("缺少租户上下文")
    execution_id = payload.get("execution_id") or new_id()
    usage = payload.get("usage") or {}
    with db.session(system=True) as s:
        s.execute(
            """INSERT INTO agent_execution
                   (id, tenant_id, agent_id, agent_version_id, engine_type, user_id, session_id,
                    trace_id, execution_status, started_at, finished_at, duration_ms, error_code)
               VALUES (%s, %s, %s, %s, %s, %s, %s, %s, %s, %s, %s, %s, %s)
               ON CONFLICT (id) DO UPDATE SET
                   execution_status=EXCLUDED.execution_status,
                   started_at=EXCLUDED.started_at,
                   finished_at=EXCLUDED.finished_at,
                   duration_ms=EXCLUDED.duration_ms,
                   error_code=EXCLUDED.error_code""",
            (execution_id, tenant_id, payload.get("agent_id"), payload.get("agent_version_id"),
             payload.get("engine_type"), payload.get("user_id"), payload.get("session_id"),
             payload.get("trace_id") or "", payload.get("status") or "SUCCEEDED",
             payload.get("started_at"), payload.get("finished_at"), payload.get("duration_ms"),
             payload.get("error_code")),
        )
        if usage:
            model = usage.get("model_name") or "unknown"
            prompt_tokens = int(usage.get("prompt_tokens") or 0)
            completion_tokens = int(usage.get("completion_tokens") or 0)
            cost = estimate_cost(model, prompt_tokens, completion_tokens)
            s.execute(
                """INSERT INTO agent_usage_record
                       (id, tenant_id, execution_id, model_provider, model_name, prompt_tokens,
                        completion_tokens, total_tokens, estimated_cost)
                   VALUES (%s, %s, %s, %s, %s, %s, %s, %s, %s)""",
                (new_id(), tenant_id, execution_id, usage.get("model_provider"), model,
                 prompt_tokens, completion_tokens, prompt_tokens + completion_tokens, cost),
            )
            s.execute(
                """INSERT INTO agent_event
                       (id, tenant_id, execution_id, event_type, event_payload, trace_id)
                   VALUES (%s, %s, %s, 'TOKEN_USAGE', %s::jsonb, %s)""",
                (new_id(), tenant_id, execution_id,
                 json.dumps({"prompt_tokens": prompt_tokens, "completion_tokens": completion_tokens,
                             "model": model, "estimated_cost": cost}), payload.get("trace_id")),
            )
    return ok(request, {"execution_id": execution_id, "ingested": True})


@app.post("/internal/events")
def ingest_events(request: Request, payload: dict = Body(default=None),
                  x_tenant_id: str = "", _: bool = Depends(require_internal)):
    events = (payload or {}).get("events") or []
    inserted = 0
    with db.session(system=True) as s:
        for event in events:
            body = event.get("payload") or {}
            execution_id = body.get("execution_id") or event.get("aggregate_id")
            tenant_id = body.get("tenant_id") or event.get("tenant_id") or x_tenant_id
            if not execution_id or not tenant_id:
                continue
            try:
                s.execute(
                    """INSERT INTO agent_event
                           (id, tenant_id, execution_id, event_type, event_payload, trace_id)
                       VALUES (%s, %s, %s, %s, %s::jsonb, %s)""",
                    (event.get("event_id") or new_id(), tenant_id, execution_id,
                     event.get("event_type") or "UNKNOWN",
                     json.dumps(body, ensure_ascii=False, default=str), body.get("trace_id")),
                )
                inserted += 1
            except Exception:
                continue
    return ok(request, {"ingested": inserted})


def _scope(ctx, all_tenants: bool = False):
    platform = all_tenants and "platform_admin" in (ctx.get("roles") or [])
    if platform:
        return "1=1", [], True
    return "tenant_id=%s", [ctx["tenant_id"]], False


@app.get("/api/v1/agentops/overview")
def overview(request: Request, days: int = 30, all_tenants: bool = False,
             ctx: dict = Depends(require("metric:read"))):
    clause, args, system = _scope(ctx, all_tenants)
    window = f"AND created_at >= NOW() - interval '{int(days)} days'"
    with db.session(system=system, tenant_id=ctx["tenant_id"]) as s:
        stats = s.fetch_one(
            f"""SELECT COUNT(1) AS total,
                       COUNT(1) FILTER (WHERE execution_status='SUCCEEDED') AS succeeded,
                       COUNT(1) FILTER (WHERE execution_status='FAILED') AS failed,
                       COUNT(DISTINCT agent_id) AS active_agents,
                       COUNT(DISTINCT user_id) AS active_users,
                       AVG(duration_ms) AS avg_duration,
                       percentile_cont(0.5) WITHIN GROUP (ORDER BY duration_ms) AS p50,
                       percentile_cont(0.95) WITHIN GROUP (ORDER BY duration_ms) AS p95,
                       percentile_cont(0.99) WITHIN GROUP (ORDER BY duration_ms) AS p99
                FROM agent_execution WHERE {clause} {window}""",
            tuple(args),
        )
        usage = s.fetch_one(
            f"""SELECT COALESCE(SUM(prompt_tokens),0) AS prompt_tokens,
                       COALESCE(SUM(completion_tokens),0) AS completion_tokens,
                       COALESCE(SUM(total_tokens),0) AS total_tokens,
                       COALESCE(SUM(estimated_cost),0) AS cost
                FROM agent_usage_record WHERE {clause} {window}""",
            tuple(args),
        )
        engines = s.fetch_all(
            f"""SELECT engine_type, COUNT(1) AS total,
                       COUNT(1) FILTER (WHERE execution_status='SUCCEEDED') AS succeeded,
                       AVG(duration_ms) AS avg_duration
                FROM agent_execution WHERE {clause} {window}
                GROUP BY engine_type""",
            tuple(args),
        )
    total = int(stats["total"] or 0)
    succeeded = int(stats["succeeded"] or 0)
    return ok(request, {
        "period_days": days,
        "executions": total,
        "succeeded": succeeded,
        "failed": int(stats["failed"] or 0),
        "success_rate": round(succeeded / total, 4) if total else 0,
        "active_agents": int(stats["active_agents"] or 0),
        "active_users": int(stats["active_users"] or 0),
        "avg_duration_ms": round(float(stats["avg_duration"] or 0), 2),
        "p50_duration_ms": round(float(stats["p50"] or 0), 2),
        "p95_duration_ms": round(float(stats["p95"] or 0), 2),
        "p99_duration_ms": round(float(stats["p99"] or 0), 2),
        "prompt_tokens": int(usage["prompt_tokens"] or 0),
        "completion_tokens": int(usage["completion_tokens"] or 0),
        "total_tokens": int(usage["total_tokens"] or 0),
        "estimated_cost": float(usage["cost"] or 0),
        "currency": "USD",
        "engines": [{
            "engine": r["engine_type"], "total": int(r["total"]),
            "succeeded": int(r["succeeded"]),
            "success_rate": round(int(r["succeeded"]) / int(r["total"]), 4) if r["total"] else 0,
            "avg_duration_ms": round(float(r["avg_duration"] or 0), 2),
        } for r in engines],
    })


@app.get("/api/v1/agentops/metrics")
def metrics(request: Request, days: int = 14, all_tenants: bool = False,
            ctx: dict = Depends(require("metric:read"))):
    clause, args, system = _scope(ctx, all_tenants)
    with db.session(system=system, tenant_id=ctx["tenant_id"]) as s:
        rows = s.fetch_all(
            f"""SELECT DATE_TRUNC('day', created_at) AS day,
                       COUNT(1) AS total,
                       COUNT(1) FILTER (WHERE execution_status='SUCCEEDED') AS succeeded,
                       COUNT(1) FILTER (WHERE execution_status='FAILED') AS failed,
                       AVG(duration_ms) AS avg_duration
                FROM agent_execution
                WHERE {clause} AND created_at >= NOW() - interval '{int(days)} days'
                GROUP BY day ORDER BY day""",
            tuple(args),
        )
        costs = s.fetch_all(
            f"""SELECT DATE_TRUNC('day', created_at) AS day,
                       COALESCE(SUM(total_tokens),0) AS tokens,
                       COALESCE(SUM(estimated_cost),0) AS cost
                FROM agent_usage_record
                WHERE {clause} AND created_at >= NOW() - interval '{int(days)} days'
                GROUP BY day ORDER BY day""",
            tuple(args),
        )
    cost_map = {r["day"]: r for r in costs}
    return ok(request, [{
        "day": r["day"].strftime("%Y-%m-%d"),
        "total": int(r["total"]), "succeeded": int(r["succeeded"]), "failed": int(r["failed"]),
        "avg_duration_ms": round(float(r["avg_duration"] or 0), 2),
        "tokens": int(cost_map.get(r["day"], {}).get("tokens") or 0),
        "cost": float(cost_map.get(r["day"], {}).get("cost") or 0),
    } for r in rows])


@app.get("/api/v1/agentops/executions")
def list_executions(request: Request, page: int = 1, page_size: int = 20, agent_id: str = "",
                    status: str = "", engine: str = "", ctx: dict = Depends(require("metric:read"))):
    page, page_size, offset = paging(page, page_size)
    clause = "tenant_id=%s"
    args = [ctx["tenant_id"]]
    if agent_id:
        clause += " AND agent_id=%s"
        args.append(agent_id)
    if status:
        clause += " AND execution_status=%s"
        args.append(status.upper())
    if engine:
        clause += " AND engine_type=%s"
        args.append(engine.upper())
    with db.session(tenant_id=ctx["tenant_id"]) as s:
        total = s.scalar(f"SELECT COUNT(1) FROM agent_execution WHERE {clause}", tuple(args))
        rows = s.fetch_all(
            f"SELECT * FROM agent_execution WHERE {clause} ORDER BY created_at DESC LIMIT %s OFFSET %s",
            tuple(args + [page_size, offset]),
        )
    return page_result(request, [execution_json(r) for r in rows], total, page, page_size)


@app.get("/api/v1/agentops/executions/{execution_id}")
def get_execution(execution_id: str, request: Request, ctx: dict = Depends(require("metric:read"))):
    with db.session(tenant_id=ctx["tenant_id"]) as s:
        row = s.fetch_one("SELECT * FROM agent_execution WHERE id=%s", (execution_id,))
        if not row:
            raise ApiError.not_found("执行记录不存在")
        usage = s.fetch_all("SELECT * FROM agent_usage_record WHERE execution_id=%s", (execution_id,))
        events = s.fetch_all(
            "SELECT * FROM agent_event WHERE execution_id=%s ORDER BY created_at LIMIT 500",
            (execution_id,),
        )
    return ok(request, {
        **execution_json(row),
        "usage": [{
            "model_provider": u["model_provider"], "model_name": u["model_name"],
            "prompt_tokens": int(u["prompt_tokens"]), "completion_tokens": int(u["completion_tokens"]),
            "total_tokens": int(u["total_tokens"]), "estimated_cost": float(u["estimated_cost"]),
        } for u in usage],
        "events": [{
            "event_id": str(e["id"]), "event_type": e["event_type"], "payload": e["event_payload"],
            "trace_id": e["trace_id"],
            "created_at": e["created_at"].isoformat() if e["created_at"] else None,
        } for e in events],
    })


@app.get("/api/v1/agentops/usage")
def usage_report(request: Request, days: int = 30, ctx: dict = Depends(require("metric:read"))):
    with db.session(tenant_id=ctx["tenant_id"]) as s:
        rows = s.fetch_all(
            """SELECT model_provider, model_name,
                      COUNT(1) AS calls,
                      COALESCE(SUM(prompt_tokens),0) AS prompt_tokens,
                      COALESCE(SUM(completion_tokens),0) AS completion_tokens,
                      COALESCE(SUM(total_tokens),0) AS total_tokens,
                      COALESCE(SUM(estimated_cost),0) AS cost
               FROM agent_usage_record
               WHERE tenant_id=%s AND created_at >= NOW() - (%s || ' days')::interval
               GROUP BY model_provider, model_name ORDER BY cost DESC""",
            (ctx["tenant_id"], int(days)),
        )
        total = s.fetch_one(
            """SELECT COALESCE(SUM(total_tokens),0) AS tokens, COALESCE(SUM(estimated_cost),0) AS cost
               FROM agent_usage_record WHERE tenant_id=%s
                 AND created_at >= NOW() - (%s || ' days')::interval""",
            (ctx["tenant_id"], int(days)),
        )
    return ok(request, {
        "days": days,
        "total_tokens": int(total["tokens"] or 0),
        "total_cost": float(total["cost"] or 0),
        "currency": "USD",
        "by_model": [{
            "provider": r["model_provider"], "model": r["model_name"], "calls": int(r["calls"]),
            "prompt_tokens": int(r["prompt_tokens"]), "completion_tokens": int(r["completion_tokens"]),
            "total_tokens": int(r["total_tokens"]), "cost": float(r["cost"]),
        } for r in rows],
    })


@app.get("/api/v1/agentops/agents")
def agent_metrics(request: Request, days: int = 30, ctx: dict = Depends(require("metric:read"))):
    with db.session(tenant_id=ctx["tenant_id"]) as s:
        rows = s.fetch_all(
            """SELECT e.agent_id, e.engine_type, COUNT(1) AS total,
                      COUNT(1) FILTER (WHERE e.execution_status='SUCCEEDED') AS succeeded,
                      AVG(e.duration_ms) AS avg_duration,
                      COALESCE(SUM(u.total_tokens),0) AS tokens,
                      COALESCE(SUM(u.estimated_cost),0) AS cost
               FROM agent_execution e
               LEFT JOIN agent_usage_record u ON u.execution_id = e.id
               WHERE e.tenant_id=%s AND e.created_at >= NOW() - (%s || ' days')::interval
               GROUP BY e.agent_id, e.engine_type ORDER BY total DESC""",
            (ctx["tenant_id"], int(days)),
        )
    return ok(request, [{
        "agent_id": str(r["agent_id"]), "engine_type": r["engine_type"], "total": int(r["total"]),
        "succeeded": int(r["succeeded"]),
        "success_rate": round(int(r["succeeded"]) / int(r["total"]), 4) if r["total"] else 0,
        "avg_duration_ms": round(float(r["avg_duration"] or 0), 2),
        "total_tokens": int(r["tokens"]), "estimated_cost": float(r["cost"]),
    } for r in rows])


@app.get("/api/v1/agentops/alerts")
def alerts(request: Request, ctx: dict = Depends(require("metric:read"))):
    with db.session(tenant_id=ctx["tenant_id"]) as s:
        stats = s.fetch_one(
            """SELECT COUNT(1) AS total,
                      COUNT(1) FILTER (WHERE execution_status='FAILED') AS failed,
                      percentile_cont(0.95) WITHIN GROUP (ORDER BY duration_ms) AS p95
               FROM agent_execution
               WHERE tenant_id=%s AND created_at >= NOW() - interval '1 day'""",
            (ctx["tenant_id"],),
        )
        cost = s.fetch_one(
            """SELECT COALESCE(SUM(estimated_cost),0) AS cost FROM agent_usage_record
               WHERE tenant_id=%s AND created_at >= NOW() - interval '1 day'""",
            (ctx["tenant_id"],),
        )
    total = int(stats["total"] or 0)
    failed = int(stats["failed"] or 0)
    p95 = float(stats["p95"] or 0)
    items = []
    if total and failed / total > 0.1:
        items.append({"level": "HIGH", "name": "执行失败率过高",
                      "detail": f"近 24 小时失败率 {failed}/{total}", "value": round(failed / total, 4)})
    if p95 > 8000:
        items.append({"level": "MEDIUM", "name": "P95 执行耗时偏高",
                      "detail": f"P95 {round(p95, 2)}ms", "value": round(p95, 2)})
    if float(cost["cost"] or 0) > 1:
        items.append({"level": "MEDIUM", "name": "Token 成本异常",
                      "detail": f"近 24 小时成本 ${float(cost['cost']):.4f}",
                      "value": float(cost["cost"])})
    if not items:
        items.append({"level": "INFO", "name": "运行状态正常", "detail": "近 24 小时无异常指标",
                      "value": 0})
    return ok(request, items)


@app.get("/api/v1/agentops/traces/{trace_id}")
def trace_detail(trace_id: str, request: Request, ctx: dict = Depends(require("metric:read"))):
    with db.session(tenant_id=ctx["tenant_id"]) as s:
        executions = s.fetch_all("SELECT * FROM agent_execution WHERE trace_id=%s", (trace_id,))
        events = s.fetch_all(
            "SELECT * FROM agent_event WHERE trace_id=%s ORDER BY created_at LIMIT 200", (trace_id,)
        )
    if not executions and not events:
        raise ApiError.not_found("Trace 不存在")
    return ok(request, {
        "trace_id": trace_id,
        "executions": [execution_json(r) for r in executions],
        "events": [{
            "event_type": e["event_type"], "payload": e["event_payload"],
            "execution_id": str(e["execution_id"]),
            "created_at": e["created_at"].isoformat() if e["created_at"] else None,
        } for e in events],
    })
