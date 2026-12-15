"""Audit 审计服务：操作审计与登录审计，追加写入且可追溯 trace。"""
import os
import sys

sys.path.insert(0, os.path.dirname(os.path.dirname(os.path.dirname(os.path.abspath(__file__)))))

from fastapi import Body, Depends, Request

from eap_platform import (ApiError, PgDb, current_auth, new_id, ok, page_result, paging,
                          require, require_internal)
from eap_platform.app import create_app

db = PgDb("audit")


def seed():
    with db.session(system=True) as s:
        s.execute("SELECT 1")


app = create_app("audit", db, seed=seed)


def audit_json(row: dict) -> dict:
    return {
        "id": str(row["id"]),
        "tenant_id": str(row["tenant_id"]) if row["tenant_id"] else None,
        "user_id": str(row["user_id"]) if row["user_id"] else None,
        "username": row["username"],
        "app_id": row["app_id"],
        "action": row["action"],
        "resource_type": row["resource_type"],
        "resource_id": row["resource_id"],
        "result": row["result"],
        "source_ip": row["source_ip"],
        "trace_id": row["trace_id"],
        "before_data": row["before_data"],
        "after_data": row["after_data"],
        "created_at": row["created_at"].isoformat() if row["created_at"] else None,
    }


def _ingest(s, event: dict):
    payload = event.get("payload") or {}
    tenant_id = payload.get("tenant_id") or event.get("tenant_id") or None
    if not tenant_id:
        tenant_id = None
    if (event.get("event_type") or "") == "audit.login":
        s.execute(
            """INSERT INTO login_audit
                   (id, tenant_id, user_id, username, result, reason, source_ip, trace_id)
               VALUES (%s, %s, %s, %s, %s, %s, %s, %s)""",
            (new_id(), tenant_id, payload.get("user_id") or None, payload.get("username"),
             payload.get("result") or "SUCCESS", payload.get("reason"), payload.get("source_ip"),
             payload.get("trace_id")),
        )
        return
    s.execute(
        """INSERT INTO audit_event
               (id, tenant_id, user_id, username, app_id, action, resource_type, resource_id,
                result, source_ip, trace_id, before_data, after_data)
           VALUES (%s, %s, %s, %s, %s, %s, %s, %s, %s, %s, %s, %s::jsonb, %s::jsonb)""",
        (
            new_id(), tenant_id, payload.get("user_id") or None, payload.get("username"),
            payload.get("app_id"), payload.get("action") or "unknown",
            payload.get("resource_type"), payload.get("resource_id"),
            payload.get("result") or "SUCCESS", payload.get("source_ip"),
            payload.get("trace_id"),
            _json(payload.get("before_data")), _json(payload.get("after_data")),
        ),
    )


def _json(value):
    import json
    return json.dumps(value, ensure_ascii=False, default=str) if value is not None else None


@app.post("/internal/audits/events")
def ingest_event(request: Request, payload: dict = Body(default=None),
                 _: bool = Depends(require_internal)):
    event = payload or {}
    with db.session(system=True) as s:
        _ingest(s, event)
    return ok(request, {"ingested": 1})


@app.post("/api/v1/audits/events")
def write_event(request: Request, payload: dict = Body(default=None),
                ctx: dict = Depends(require("audit:read"))):
    event = {"event_type": "audit.record", "payload": {**(payload or {}), "tenant_id": ctx["tenant_id"]}}
    with db.session(tenant_id=ctx["tenant_id"]) as s:
        _ingest(s, event)
    return ok(request, {"ingested": 1})


@app.get("/api/v1/audits/events")
def list_events(request: Request, page: int = 1, page_size: int = 20,
                action: str = "", resource_type: str = "", result: str = "",
                keyword: str = "", ctx: dict = Depends(require("audit:read"))):
    page, page_size, offset = paging(page, page_size)
    is_platform_admin = "platform_admin" in (ctx.get("roles") or [])
    clause = "1=1"
    args = []
    if not is_platform_admin:
        clause += " AND tenant_id=%s"
        args.append(ctx["tenant_id"])
    if action:
        clause += " AND action ILIKE %s"
        args.append(f"%{action}%")
    if resource_type:
        clause += " AND resource_type=%s"
        args.append(resource_type)
    if result:
        clause += " AND result=%s"
        args.append(result.upper())
    if keyword:
        clause += " AND (username ILIKE %s OR action ILIKE %s OR resource_id ILIKE %s)"
        args += [f"%{keyword}%"] * 3
    with db.session(system=is_platform_admin, tenant_id=ctx["tenant_id"]) as s:
        total = s.scalar(f"SELECT COUNT(1) FROM audit_event WHERE {clause}", tuple(args))
        rows = s.fetch_all(
            f"SELECT * FROM audit_event WHERE {clause} ORDER BY created_at DESC LIMIT %s OFFSET %s",
            tuple(args + [page_size, offset]),
        )
    return page_result(request, [audit_json(r) for r in rows], total, page, page_size)


@app.get("/api/v1/audits/login-events")
def list_login_events(request: Request, page: int = 1, page_size: int = 20,
                      result: str = "", ctx: dict = Depends(require("audit:read"))):
    page, page_size, offset = paging(page, page_size)
    is_platform_admin = "platform_admin" in (ctx.get("roles") or [])
    clause = "1=1"
    args = []
    if not is_platform_admin:
        clause += " AND tenant_id=%s"
        args.append(ctx["tenant_id"])
    if result:
        clause += " AND result=%s"
        args.append(result.upper())
    with db.session(system=is_platform_admin, tenant_id=ctx["tenant_id"]) as s:
        total = s.scalar(f"SELECT COUNT(1) FROM login_audit WHERE {clause}", tuple(args))
        rows = s.fetch_all(
            f"SELECT * FROM login_audit WHERE {clause} ORDER BY created_at DESC LIMIT %s OFFSET %s",
            tuple(args + [page_size, offset]),
        )
    return page_result(request, [{
        "id": str(r["id"]), "tenant_id": str(r["tenant_id"]) if r["tenant_id"] else None,
        "user_id": str(r["user_id"]) if r["user_id"] else None, "username": r["username"],
        "result": r["result"], "reason": r["reason"], "source_ip": r["source_ip"],
        "trace_id": r["trace_id"],
        "created_at": r["created_at"].isoformat() if r["created_at"] else None,
    } for r in rows], total, page, page_size)


@app.get("/api/v1/audits/stats")
def audit_stats(request: Request, ctx: dict = Depends(require("audit:read"))):
    is_platform_admin = "platform_admin" in (ctx.get("roles") or [])
    clause = "1=1"
    args = []
    if not is_platform_admin:
        clause += " AND tenant_id=%s"
        args.append(ctx["tenant_id"])
    with db.session(system=is_platform_admin, tenant_id=ctx["tenant_id"]) as s:
        rows = s.fetch_all(
            f"""SELECT resource_type, result, COUNT(1) AS total FROM audit_event
                WHERE {clause} GROUP BY resource_type, result ORDER BY total DESC""",
            tuple(args),
        )
        logins = s.fetch_all(
            f"SELECT result, COUNT(1) AS total FROM login_audit WHERE {clause} GROUP BY result",
            tuple(args),
        )
    return ok(request, {
        "by_resource": [{"resource_type": r["resource_type"], "result": r["result"],
                         "total": int(r["total"])} for r in rows],
        "login": [{"result": r["result"], "total": int(r["total"])} for r in logins],
    })


@app.get("/api/v1/audits/events/{event_id}")
def get_event(event_id: str, request: Request, ctx: dict = Depends(require("audit:read"))):
    with db.session(tenant_id=ctx["tenant_id"]) as s:
        row = s.fetch_one("SELECT * FROM audit_event WHERE id=%s", (event_id,))
    if not row:
        raise ApiError.not_found("审计事件不存在")
    return ok(request, audit_json(row))
