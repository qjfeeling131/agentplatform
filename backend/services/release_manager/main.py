"""Release Manager：发布、灰度规则（租户/用户/比例/版本/默认）与流量路由决策。"""
import hashlib
import json
import os
import sys

sys.path.insert(0, os.path.dirname(os.path.dirname(os.path.dirname(os.path.abspath(__file__)))))

from fastapi import Body, Depends, Header, Request

from eap_platform import (ApiError, PgDb, client, current_auth, new_id, ok, page_result, paging,
                          require, require_internal, stable_uuid)
from eap_platform.app import create_app
from eap_platform.audit import record_audit

db = PgDb("release-manager")

TENANT_ID = stable_uuid("tenant", "xingchi")


def _release_id(code: str, version: str) -> str:
    return stable_uuid("release", code, version)


def seed():
    with db.session(system=True) as s:
        if s.scalar("SELECT COUNT(1) FROM agent_release") > 0:
            return
        plans = [
            ("customer_service", "1.0.0", "1.0.0", "DSH", "ACTIVE", 100, "DEFAULT", {}, 100),
            ("customer_service", "1.1.0", "1.1.0", "DSH", "ACTIVE", 30, "USER",
             {"user_ids": [stable_uuid("user", "pm")]}, 10),
            ("customer_service", "1.1.0", "1.1.0", "DSH", "ACTIVE", 30, "PERCENTAGE",
             {"percentage": 30}, 50),
            ("ticket_assistant", "1.0.0", "1.0.0", "LANGGRAPH", "ACTIVE", 100, "DEFAULT", {}, 100),
        ]
        created = {}
        for code, version, release_version, engine, status, traffic, rule_type, rule_config, priority in plans:
            agent_id = stable_uuid("agent", code)
            version_id = stable_uuid("agent-version", code, version)
            release_id = _release_id(code, release_version)
            if release_id not in created:
                s.execute(
                    """INSERT INTO agent_release
                           (id, tenant_id, agent_id, agent_version_id, release_status,
                            traffic_percentage, release_config, created_by)
                       VALUES (%s, %s, %s, %s, %s, %s, %s::jsonb, %s)""",
                    (release_id, TENANT_ID, agent_id, version_id, status, traffic,
                     json.dumps({"version": release_version, "engine_type": engine}),
                     stable_uuid("user", "release")),
                )
                created[release_id] = True
            s.execute(
                """INSERT INTO agent_release_rule
                       (id, tenant_id, release_id, rule_type, rule_config, priority)
                   VALUES (%s, %s, %s, %s, %s::jsonb, %s)""",
                (new_id(), TENANT_ID, release_id, rule_type,
                 json.dumps(rule_config), priority),
            )


app = create_app("release-manager", db, seed=seed, outbox=True)


def _json(value):
    return json.dumps(value, ensure_ascii=False, default=str)


def release_json(row: dict, rules=None) -> dict:
    config = row.get("release_config") or {}
    data = {
        "id": str(row["id"]),
        "agent_id": str(row["agent_id"]),
        "agent_version_id": str(row["agent_version_id"]),
        "version": config.get("version"),
        "engine_type": config.get("engine_type"),
        "release_status": row["release_status"],
        "traffic_percentage": int(row["traffic_percentage"]),
        "release_config": config,
        "created_at": row["created_at"].isoformat() if row["created_at"] else None,
    }
    if rules is not None:
        data["rules"] = [rule_json(r) for r in rules]
    return data


def rule_json(row: dict) -> dict:
    return {
        "id": str(row["id"]),
        "release_id": str(row["release_id"]),
        "rule_type": row["rule_type"],
        "rule_config": row["rule_config"],
        "priority": int(row["priority"]),
        "enabled": row["enabled"],
    }


def _bucket(tenant_id: str, user_id: str, agent_id: str) -> int:
    raw = f"{tenant_id}:{user_id or tenant_id}:{agent_id}".encode()
    return int(hashlib.sha256(raw).hexdigest()[:8], 16) % 100


@app.get("/api/v1/release-manager/releases")
def list_releases(request: Request, page: int = 1, page_size: int = 50, agent_id: str = "",
                  status: str = "", ctx: dict = Depends(current_auth)):
    page, page_size, offset = paging(page, page_size)
    clause = "tenant_id=%s"
    args = [ctx["tenant_id"]]
    if agent_id:
        clause += " AND agent_id=%s"
        args.append(agent_id)
    if status:
        clause += " AND release_status=%s"
        args.append(status.upper())
    with db.session(tenant_id=ctx["tenant_id"]) as s:
        total = s.scalar(f"SELECT COUNT(1) FROM agent_release WHERE {clause}", tuple(args))
        rows = s.fetch_all(
            f"SELECT * FROM agent_release WHERE {clause} ORDER BY created_at DESC LIMIT %s OFFSET %s",
            tuple(args + [page_size, offset]),
        )
        items = []
        for row in rows:
            rules = s.fetch_all(
                "SELECT * FROM agent_release_rule WHERE release_id=%s ORDER BY priority", (row["id"],)
            )
            items.append(release_json(row, rules))
    return page_result(request, items, total, page, page_size)


@app.post("/api/v1/release-manager/releases")
def create_release(request: Request, payload: dict = Body(default=None),
                   ctx: dict = Depends(require("release:write"))):
    return _create_release(request, payload or {}, ctx)


@app.get("/api/v1/release-manager/releases/{release_id}")
def get_release(release_id: str, request: Request, ctx: dict = Depends(current_auth)):
    with db.session(tenant_id=ctx["tenant_id"]) as s:
        row = s.fetch_one("SELECT * FROM agent_release WHERE id=%s", (release_id,))
        if not row:
            raise ApiError.not_found("发布记录不存在")
        rules = s.fetch_all("SELECT * FROM agent_release_rule WHERE release_id=%s ORDER BY priority",
                            (release_id,))
    return ok(request, release_json(row, rules))


@app.put("/api/v1/release-manager/releases/{release_id}")
def update_release(release_id: str, request: Request, payload: dict = Body(default=None),
                   ctx: dict = Depends(require("release:write"))):
    payload = payload or {}
    with db.session(tenant_id=ctx["tenant_id"]) as s:
        row = s.fetch_one("SELECT * FROM agent_release WHERE id=%s", (release_id,))
        if not row:
            raise ApiError.not_found("发布记录不存在")
        if "traffic_percentage" in payload:
            traffic = int(payload["traffic_percentage"])
            if not 0 <= traffic <= 100:
                raise ApiError.bad("traffic_percentage 取值范围 0-100")
            s.execute("UPDATE agent_release SET traffic_percentage=%s, updated_at=NOW() WHERE id=%s",
                      (traffic, release_id))
        if payload.get("release_status"):
            s.execute("UPDATE agent_release SET release_status=%s, updated_at=NOW() WHERE id=%s",
                      (str(payload["release_status"]).upper(), release_id))
        record_audit(s, ctx, "release.update", "agent_release", release_id, after=payload)
    return ok(request, {"updated": True})


@app.post("/api/v1/release-manager/releases/{release_id}/promote")
def promote(release_id: str, request: Request, ctx: dict = Depends(require("release:approve"))):
    with db.session(tenant_id=ctx["tenant_id"]) as s:
        row = s.fetch_one("SELECT * FROM agent_release WHERE id=%s", (release_id,))
        if not row:
            raise ApiError.not_found("发布记录不存在")
        s.execute(
            """UPDATE agent_release SET release_status='ACTIVE', traffic_percentage=100,
                   updated_at=NOW() WHERE id=%s""",
            (release_id,),
        )
        record_audit(s, ctx, "release.promote", "agent_release", release_id)
    return ok(request, {"id": release_id, "release_status": "ACTIVE", "traffic_percentage": 100})


@app.post("/api/v1/release-manager/releases/{release_id}/rollback")
def rollback(release_id: str, request: Request, payload: dict = Body(default=None),
             ctx: dict = Depends(require("release:rollback"))):
    with db.session(tenant_id=ctx["tenant_id"]) as s:
        row = s.fetch_one("SELECT * FROM agent_release WHERE id=%s", (release_id,))
        if not row:
            raise ApiError.not_found("发布记录不存在")
        s.execute("UPDATE agent_release SET release_status='ROLLED_BACK', updated_at=NOW() WHERE id=%s",
                  (release_id,))
        s.execute("UPDATE agent_release_rule SET enabled=FALSE WHERE release_id=%s", (release_id,))
        record_audit(s, ctx, "release.rollback", "agent_release", release_id,
                     after={"reason": (payload or {}).get("reason")})
    return ok(request, {"id": release_id, "release_status": "ROLLED_BACK"})


@app.get("/api/v1/release-manager/releases/{release_id}/rules")
def list_rules(release_id: str, request: Request, ctx: dict = Depends(current_auth)):
    with db.session(tenant_id=ctx["tenant_id"]) as s:
        rows = s.fetch_all("SELECT * FROM agent_release_rule WHERE release_id=%s ORDER BY priority",
                           (release_id,))
    return ok(request, [rule_json(r) for r in rows])


@app.post("/api/v1/release-manager/releases/{release_id}/rules")
def create_rule(release_id: str, request: Request, payload: dict = Body(default=None),
                ctx: dict = Depends(require("release:write"))):
    payload = payload or {}
    rule_type = str(payload.get("rule_type") or "").upper()
    if rule_type not in ("TENANT", "USER", "PERCENTAGE", "VERSION", "DEFAULT"):
        raise ApiError.bad("rule_type 仅支持 TENANT/USER/PERCENTAGE/VERSION/DEFAULT")
    with db.session(tenant_id=ctx["tenant_id"]) as s:
        if not s.fetch_one("SELECT 1 FROM agent_release WHERE id=%s", (release_id,)):
            raise ApiError.not_found("发布记录不存在")
        rule_id = new_id()
        s.execute(
            """INSERT INTO agent_release_rule
                   (id, tenant_id, release_id, rule_type, rule_config, priority, enabled)
               VALUES (%s, %s, %s, %s, %s::jsonb, %s, %s)""",
            (rule_id, ctx["tenant_id"], release_id, rule_type,
             _json(payload.get("rule_config") or {}), int(payload.get("priority", 100)),
             bool(payload.get("enabled", True))),
        )
        record_audit(s, ctx, "release.rule.create", "agent_release_rule", rule_id,
                     after={"rule_type": rule_type})
    return ok(request, {"id": rule_id, "rule_type": rule_type})


@app.put("/api/v1/release-manager/releases/{release_id}/rules/{rule_id}")
def update_rule(release_id: str, rule_id: str, request: Request,
                payload: dict = Body(default=None), ctx: dict = Depends(require("release:write"))):
    payload = payload or {}
    with db.session(tenant_id=ctx["tenant_id"]) as s:
        row = s.fetch_one("SELECT * FROM agent_release_rule WHERE id=%s AND release_id=%s",
                          (rule_id, release_id))
        if not row:
            raise ApiError.not_found("规则不存在")
        s.execute(
            """UPDATE agent_release_rule SET rule_config=%s::jsonb, priority=%s, enabled=%s
               WHERE id=%s""",
            (_json(payload.get("rule_config", row["rule_config"])),
             int(payload.get("priority", row["priority"])),
             bool(payload.get("enabled", row["enabled"])), rule_id),
        )
        record_audit(s, ctx, "release.rule.update", "agent_release_rule", rule_id, after=payload)
    return ok(request, {"updated": True})


@app.delete("/api/v1/release-manager/releases/{release_id}/rules/{rule_id}")
def delete_rule(release_id: str, rule_id: str, request: Request,
                ctx: dict = Depends(require("release:write"))):
    with db.session(tenant_id=ctx["tenant_id"]) as s:
        cur = s.execute("DELETE FROM agent_release_rule WHERE id=%s AND release_id=%s",
                        (rule_id, release_id))
        if cur.rowcount == 0:
            raise ApiError.not_found("规则不存在")
        record_audit(s, ctx, "release.rule.delete", "agent_release_rule", rule_id)
    return ok(request, {"deleted": True})


def _create_release(request, payload: dict, ctx: dict):
    agent_id = payload.get("agent_id")
    version_id = payload.get("agent_version_id")
    if not agent_id or not version_id:
        raise ApiError.bad("agent_id 与 agent_version_id 必填")
    release_id = new_id()
    config = {"version": payload.get("version"), "engine_type": payload.get("engine_type")}
    with db.session(tenant_id=ctx["tenant_id"]) as s:
        s.execute(
            """INSERT INTO agent_release
                   (id, tenant_id, agent_id, agent_version_id, release_status,
                    traffic_percentage, release_config, created_by)
               VALUES (%s, %s, %s, %s, 'ACTIVE', %s, %s::jsonb, %s)""",
            (release_id, ctx["tenant_id"], agent_id, version_id,
             int(payload.get("traffic_percentage", 100)), _json(config), ctx["user_id"]),
        )
        s.execute(
            """INSERT INTO agent_release_rule
                   (id, tenant_id, release_id, rule_type, rule_config, priority)
               VALUES (%s, %s, %s, 'DEFAULT', '{}'::jsonb, 100)""",
            (new_id(), ctx["tenant_id"], release_id),
        )
        record_audit(s, ctx, "release.create", "agent_release", release_id, after=config)
    return ok(request, {"id": release_id, "release_status": "ACTIVE",
                        "traffic_percentage": int(payload.get("traffic_percentage", 100)),
                        **config})


# ------------------------------ 内部接口 ------------------------------
@app.post("/internal/releases")
def internal_create_release(request: Request, payload: dict = Body(default=None),
                            x_tenant_id: str = Header(default=""),
                            _: bool = Depends(require_internal)):
    payload = payload or {}
    ctx = {
        "tenant_id": x_tenant_id or payload.get("tenant_id"),
        "user_id": payload.get("operator_id"),
        "username": "lifecycle",
    }
    if not ctx["tenant_id"]:
        raise ApiError.tenant_missing("缺少租户上下文")
    return _create_release(request, payload, ctx)


@app.post("/internal/routing/resolve")
def resolve_route(request: Request, payload: dict = Body(default=None),
                  x_tenant_id: str = Header(default=""), _: bool = Depends(require_internal)):
    payload = payload or {}
    tenant_id = x_tenant_id or payload.get("tenant_id")
    user_id = payload.get("user_id") or ""
    agent_id = payload.get("agent_id")
    if not tenant_id or not agent_id:
        raise ApiError.bad("tenant_id 与 agent_id 必填")
    with db.session(system=True) as s:
        releases = s.fetch_all(
            """SELECT * FROM agent_release
               WHERE tenant_id=%s AND agent_id=%s AND release_status='ACTIVE'
               ORDER BY created_at DESC""",
            (tenant_id, agent_id),
        )
        rules = []
        for release in releases:
            for rule in s.fetch_all(
                """SELECT * FROM agent_release_rule
                   WHERE release_id=%s AND enabled=TRUE ORDER BY priority""",
                (release["id"],),
            ):
                rules.append((rule, release))
    rules.sort(key=lambda item: int(item[0]["priority"]))
    bucket = _bucket(tenant_id, user_id, agent_id)
    for rule, release in rules:
        rule_type = rule["rule_type"]
        config = rule["rule_config"] or {}
        matched = False
        if rule_type == "USER":
            matched = user_id in (config.get("user_ids") or [])
        elif rule_type == "TENANT":
            matched = tenant_id in (config.get("tenant_ids") or [])
        elif rule_type == "PERCENTAGE":
            matched = bucket < int(config.get("percentage", 0))
        elif rule_type == "VERSION":
            matched = True
        elif rule_type == "DEFAULT":
            matched = True
        if matched:
            release_config = release["release_config"] or {}
            return ok(request, {
                "agent_id": agent_id,
                "tenant_id": tenant_id,
                "release_id": str(release["id"]),
                "agent_version_id": str(release["agent_version_id"]),
                "engine_type": release_config.get("engine_type") or "DSH",
                "version": release_config.get("version"),
                "matched_rule": rule_type,
                "bucket": bucket,
            })
    # 无发布记录时回退到 Registry 当前版本
    agent = client.get_soft(client.service("agent-registry", f"/internal/agents/{agent_id}"),
                            extra_headers={"x-tenant-id": tenant_id})
    if not agent or not agent.get("current_version_id"):
        raise ApiError.not_found("Agent 无可路由的发布版本")
    return ok(request, {
        "agent_id": agent_id,
        "tenant_id": tenant_id,
        "release_id": None,
        "agent_version_id": agent["current_version_id"],
        "engine_type": agent.get("engine_type") or "DSH",
        "version": agent.get("current_version"),
        "matched_rule": "REGISTRY_FALLBACK",
        "bucket": bucket,
    })
