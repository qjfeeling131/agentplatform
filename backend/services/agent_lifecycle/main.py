"""Agent Lifecycle：创建、提交、审批、发布、下线状态流转与发布记录。"""
import os
import sys

sys.path.insert(0, os.path.dirname(os.path.dirname(os.path.dirname(os.path.abspath(__file__)))))

from fastapi import Body, Depends, Request

from eap_platform import (ApiError, PgDb, client, current_auth, new_id, ok, require,
                          require_internal, stable_uuid)
from eap_platform.app import create_app
from eap_platform.audit import record_audit
from eap_platform.outbox import enqueue

db = PgDb("agent-lifecycle")

TENANT_ID = stable_uuid("tenant", "xingchi")
SEEDED_AGENTS = [
    ("customer_service", "智能客服 Agent", "DSH", "1.0.0"),
    ("ticket_assistant", "售后工单助手", "LANGGRAPH", "1.0.0"),
]


def seed():
    with db.session(system=True) as s:
        if s.scalar("SELECT COUNT(1) FROM published_agent") > 0:
            return
        for code, name, engine, version in SEEDED_AGENTS:
            agent_id = stable_uuid("agent", code)
            version_id = stable_uuid("agent-version", code, version)
            s.execute(
                """INSERT INTO published_agent
                       (id, tenant_id, agent_id, version_id, version, engine_type, published_by)
                   VALUES (%s, %s, %s, %s, %s, %s, %s)""",
                (new_id(), TENANT_ID, agent_id, version_id, version, engine, stable_uuid("user", "release")),
            )
            s.execute(
                """INSERT INTO lifecycle_event
                       (id, tenant_id, agent_id, from_status, to_status, action, operator_id, detail)
                   VALUES (%s, %s, %s, 'DRAFT', 'PUBLISHED', 'publish', %s, %s::jsonb)""",
                (new_id(), TENANT_ID, agent_id, stable_uuid("user", "release"),
                 '{"version": "%s", "engine": "%s"}' % (version, engine)),
            )


app = create_app("agent-lifecycle", db, seed=seed, outbox=True)


def _agent(agent_id: str):
    return client.get(client.service("agent-registry", f"/internal/agents/{agent_id}"))


def _record(s, ctx, agent_id, action, from_status, to_status, detail=None):
    s.execute(
        """INSERT INTO lifecycle_event
               (id, tenant_id, agent_id, from_status, to_status, action, operator_id, detail)
           VALUES (%s, %s, %s, %s, %s, %s, %s, %s::jsonb)""",
        (new_id(), ctx["tenant_id"], agent_id, from_status, to_status, action, ctx["user_id"],
         _json(detail or {})),
    )
    record_audit(s, ctx, f"agent.lifecycle.{action}", "agent_definition", agent_id,
                 after={"from": from_status, "to": to_status})
    enqueue(s, "agent", agent_id, ctx["tenant_id"], f"agent.lifecycle.{action}",
            {"agent_id": agent_id, "from": from_status, "to": to_status})


def _json(value):
    import json
    return json.dumps(value, ensure_ascii=False, default=str)


@app.post("/api/v1/agent-lifecycle/agents/{agent_id}/submit")
def submit(agent_id: str, request: Request, ctx: dict = Depends(require("agent:write"))):
    agent = _agent(agent_id)
    if agent.get("status") == "OFFLINE":
        raise ApiError.conflict("已下线 Agent 不能直接提交")
    with db.session(tenant_id=ctx["tenant_id"]) as s:
        _record(s, ctx, agent_id, "submit", agent.get("status", "DRAFT"), "SUBMITTED",
                {"version": agent.get("current_version")})
    return ok(request, {"agent_id": agent_id, "status": "SUBMITTED"})


@app.post("/api/v1/agent-lifecycle/agents/{agent_id}/approve")
def approve(agent_id: str, request: Request, ctx: dict = Depends(require("release:approve"))):
    _agent(agent_id)
    with db.session(tenant_id=ctx["tenant_id"]) as s:
        _record(s, ctx, agent_id, "approve", "SUBMITTED", "APPROVED")
    return ok(request, {"agent_id": agent_id, "status": "APPROVED"})


@app.post("/api/v1/agent-lifecycle/agents/{agent_id}/publish")
def publish(agent_id: str, request: Request, payload: dict = Body(default=None),
            ctx: dict = Depends(require("release:write"))):
    payload = payload or {}
    agent = _agent(agent_id)
    version_id = payload.get("version_id") or agent.get("current_version_id")
    if not version_id:
        raise ApiError.bad("缺少待发布版本")
    version = client.get(client.service("agent-registry", f"/internal/agents/{agent_id}/versions/{version_id}"))
    registry_result = client.post(
        client.service("agent-registry", f"/internal/agents/{agent_id}/publish"),
        {"version_id": version_id, "operator_id": ctx["user_id"]},
        {"x-tenant-id": ctx["tenant_id"]},
    )
    release = client.post(
        client.service("release-manager", "/internal/releases"),
        {
            "agent_id": agent_id,
            "agent_version_id": version_id,
            "version": version["version"],
            "engine_type": version["engine_type"],
            "traffic_percentage": int(payload.get("traffic_percentage", 100)),
            "operator_id": ctx["user_id"],
        },
        {"x-tenant-id": ctx["tenant_id"]},
    )
    with db.session(tenant_id=ctx["tenant_id"]) as s:
        current = s.fetch_one("SELECT * FROM published_agent WHERE agent_id=%s", (agent_id,))
        if current:
            s.execute(
                """UPDATE published_agent SET version_id=%s, version=%s, engine_type=%s,
                       publish_status='PUBLISHED', published_by=%s, published_at=NOW()
                   WHERE agent_id=%s""",
                (version_id, version["version"], version["engine_type"], ctx["user_id"], agent_id),
            )
        else:
            s.execute(
                """INSERT INTO published_agent
                       (id, tenant_id, agent_id, version_id, version, engine_type, published_by)
                   VALUES (%s, %s, %s, %s, %s, %s, %s)""",
                (new_id(), ctx["tenant_id"], agent_id, version_id, version["version"],
                 version["engine_type"], ctx["user_id"]),
            )
        _record(s, ctx, agent_id, "publish", "APPROVED", "PUBLISHED",
                {"version": version["version"], "release_id": release.get("id")})
    return ok(request, {**registry_result, "release_id": release.get("id"),
                        "release_status": release.get("release_status")})


@app.post("/api/v1/agent-lifecycle/agents/{agent_id}/offline")
def offline(agent_id: str, request: Request, payload: dict = Body(default=None),
            ctx: dict = Depends(require("release:write"))):
    client.post(client.service("agent-registry", f"/internal/agents/{agent_id}/status"),
                {"status": "OFFLINE"}, {"x-tenant-id": ctx["tenant_id"]})
    with db.session(tenant_id=ctx["tenant_id"]) as s:
        s.execute(
            "UPDATE published_agent SET publish_status='OFFLINE' WHERE agent_id=%s", (agent_id,)
        )
        _record(s, ctx, agent_id, "offline", "PUBLISHED", "OFFLINE",
                {"reason": (payload or {}).get("reason")})
    return ok(request, {"agent_id": agent_id, "status": "OFFLINE"})


@app.get("/api/v1/agent-lifecycle/agents/{agent_id}/timeline")
def timeline(agent_id: str, request: Request, ctx: dict = Depends(current_auth)):
    with db.session(tenant_id=ctx["tenant_id"]) as s:
        rows = s.fetch_all(
            "SELECT * FROM lifecycle_event WHERE agent_id=%s ORDER BY created_at DESC", (agent_id,)
        )
    return ok(request, [{
        "id": str(r["id"]), "agent_id": str(r["agent_id"]), "from_status": r["from_status"],
        "to_status": r["to_status"], "action": r["action"], "detail": r["detail"],
        "operator_id": str(r["operator_id"]) if r["operator_id"] else None,
        "created_at": r["created_at"].isoformat() if r["created_at"] else None,
    } for r in rows])


@app.get("/api/v1/agent-lifecycle/published")
def list_published(request: Request, ctx: dict = Depends(current_auth)):
    with db.session(tenant_id=ctx["tenant_id"]) as s:
        rows = s.fetch_all("SELECT * FROM published_agent ORDER BY published_at DESC")
    return ok(request, [{
        "agent_id": str(r["agent_id"]), "version_id": str(r["version_id"]), "version": r["version"],
        "engine_type": r["engine_type"], "publish_status": r["publish_status"],
        "published_at": r["published_at"].isoformat() if r["published_at"] else None,
    } for r in rows])


@app.get("/internal/agents/{agent_id}/published")
def internal_published(agent_id: str, request: Request, x_tenant_id: str = "",
                       _: bool = Depends(require_internal)):
    with db.session(system=True) as s:
        row = s.fetch_one("SELECT * FROM published_agent WHERE agent_id=%s", (agent_id,))
    if not row:
        raise ApiError.not_found("Agent 尚未发布")
    if x_tenant_id and str(row["tenant_id"]) != x_tenant_id:
        raise ApiError.tenant_violation("Agent 不属于当前租户")
    return ok(request, {
        "agent_id": str(row["agent_id"]), "version_id": str(row["version_id"]),
        "version": row["version"], "engine_type": row["engine_type"],
        "publish_status": row["publish_status"],
    })
