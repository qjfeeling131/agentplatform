"""Tenant 租户服务：租户、组织、成员关系、配置、隔离策略与配额。"""
import os
import sys

sys.path.insert(0, os.path.dirname(os.path.dirname(os.path.dirname(os.path.abspath(__file__)))))

from fastapi import Body, Depends, Request

from eap_platform import (ApiError, PgDb, current_auth, new_id, ok, page_result, paging,
                          require, require_internal, stable_uuid)
from eap_platform.app import create_app
from eap_platform.audit import record_audit
from eap_platform.tools import as_uuid

db = PgDb("tenant")

TENANT_ID = stable_uuid("tenant", "xingchi")
DEMO_MEMBERS = [
    ("admin", "platform_admin"),
    ("pm", "agent_pm"),
    ("dev", "agent_dev"),
    ("qa", "agent_qa"),
    ("release", "release_manager"),
    ("user", "business_user"),
    ("auditor", "auditor"),
]


def seed():
    with db.session(system=True) as s:
        if s.scalar("SELECT COUNT(1) FROM sys_tenant") > 0:
            return
        s.execute(
            """INSERT INTO sys_tenant(id, tenant_code, tenant_name, isolation_mode, status, created_at)
               VALUES (%s, 'xingchi', '星驰新能源集团', 'SHARED', 'ACTIVE', NOW() - interval '60 days')""",
            (TENANT_ID,),
        )
        s.execute(
            """INSERT INTO sys_tenant_policy(tenant_id, isolation_level, rls_enabled, description)
               VALUES (%s, 'L1', TRUE, '共享数据库 + tenant_id + RLS 第二道防线')""",
            (TENANT_ID,),
        )
        hq = stable_uuid("org", "xingchi", "hq")
        rd = stable_uuid("org", "xingchi", "rd")
        for org_id, code, name, parent in (
            (hq, "HQ", "集团总部", None),
            (rd, "RD", "研发中心", hq),
            (stable_uuid("org", "xingchi", "delivery"), "DELIVERY", "交付中心", hq),
        ):
            s.execute(
                """INSERT INTO sys_organization(id, tenant_id, org_code, org_name, parent_id)
                   VALUES (%s, %s, %s, %s, %s)""",
                (org_id, TENANT_ID, code, name, parent),
            )
        for username, role in DEMO_MEMBERS:
            s.execute(
                """INSERT INTO sys_tenant_member(id, tenant_id, user_id, member_role, joined_at)
                   VALUES (%s, %s, %s, %s, NOW() - interval '50 days')""",
                (new_id(), TENANT_ID, stable_uuid("user", username), role),
            )
        for key, value in (
            ("brand.name", '"星驰新能源"'),
            ("agent.max_versions", "20"),
            ("execution.default_timeout", "120"),
            ("security.mfa_required", "false"),
        ):
            s.execute(
                """INSERT INTO sys_tenant_config(id, tenant_id, config_key, config_value)
                   VALUES (%s, %s, %s, %s::jsonb)""",
                (new_id(), TENANT_ID, key, value),
            )
        for resource, quota in (("agent", 50), ("execution_per_day", 100000), ("storage_gb", 100)):
            s.execute(
                """INSERT INTO sys_tenant_quota(id, tenant_id, resource_type, quota, used)
                   VALUES (%s, %s, %s, %s, 0)""",
                (new_id(), TENANT_ID, resource, quota),
            )
        # 默认平台管理员拥有其他演示租户
        s.execute(
            """INSERT INTO sys_tenant(id, tenant_code, tenant_name, isolation_mode, status)
               VALUES (%s, 'lanyue', '蓝月供应链', 'SHARED', 'ACTIVE')""",
            (stable_uuid("tenant", "lanyue"),),
        )


app = create_app("tenant", db, seed=seed, outbox=True)


def tenant_json(row: dict, policy=None, quotas=None, member_count=None) -> dict:
    data = {
        "id": str(row["id"]),
        "tenant_code": row["tenant_code"],
        "tenant_name": row["tenant_name"],
        "isolation_mode": row["isolation_mode"],
        "status": row["status"],
        "created_at": row["created_at"].isoformat() if row.get("created_at") else None,
    }
    if policy:
        data["policy"] = {"isolation_level": policy["isolation_level"],
                          "rls_enabled": policy["rls_enabled"],
                          "description": policy.get("description")}
    if quotas is not None:
        data["quotas"] = quotas
    if member_count is not None:
        data["member_count"] = member_count
    return data


def _load_tenant(s, tenant_id: str):
    return s.fetch_one("SELECT * FROM sys_tenant WHERE id=%s", (tenant_id,))


def _quota_list(s, tenant_id: str):
    rows = s.fetch_all("SELECT * FROM sys_tenant_quota WHERE tenant_id=%s ORDER BY resource_type", (tenant_id,))
    return [{"resource_type": r["resource_type"], "quota": r["quota"], "used": r["used"]} for r in rows]


@app.get("/api/v1/tenants/current")
def current_tenant(request: Request, ctx: dict = Depends(current_auth)):
    with db.session(tenant_id=ctx["tenant_id"]) as s:
        row = _load_tenant(s, ctx["tenant_id"])
        if not row:
            raise ApiError.tenant_missing()
        policy = s.fetch_one("SELECT * FROM sys_tenant_policy WHERE tenant_id=%s", (ctx["tenant_id"],))
        quotas = _quota_list(s, ctx["tenant_id"])
        count = s.scalar("SELECT COUNT(1) FROM sys_tenant_member WHERE tenant_id=%s AND status='ACTIVE'",
                         (ctx["tenant_id"],))
    return ok(request, tenant_json(row, policy, quotas, count))


@app.get("/api/v1/tenants")
def list_tenants(request: Request, page: int = 1, page_size: int = 20,
                 ctx: dict = Depends(require("tenant:read"))):
    page, page_size, offset = paging(page, page_size)
    is_platform_admin = "platform_admin" in (ctx.get("roles") or [])
    with db.session(system=True) as s:
        if is_platform_admin:
            total = s.scalar("SELECT COUNT(1) FROM sys_tenant")
            rows = s.fetch_all("SELECT * FROM sys_tenant ORDER BY created_at LIMIT %s OFFSET %s",
                               (page_size, offset))
        else:
            rows = s.fetch_all(
                """SELECT t.* FROM sys_tenant t
                   JOIN sys_tenant_member m ON m.tenant_id = t.id
                   WHERE m.user_id=%s""",
                (ctx["user_id"],),
            )
            total = len(rows)
        items = [tenant_json(r) for r in rows]
    return page_result(request, items, total, page, page_size)


@app.post("/api/v1/tenants")
def create_tenant(request: Request, payload: dict = Body(default=None),
                  ctx: dict = Depends(require("tenant:write"))):
    if "platform_admin" not in (ctx.get("roles") or []):
        raise ApiError.forbidden("仅平台管理员可创建租户")
    payload = payload or {}
    code = str(payload.get("tenant_code") or "").strip()
    name = str(payload.get("tenant_name") or "").strip()
    if not code or not name:
        raise ApiError.bad("tenant_code 与 tenant_name 必填")
    tenant_id = new_id()
    with db.session(system=True) as s:
        if s.fetch_one("SELECT 1 FROM sys_tenant WHERE tenant_code=%s", (code,)):
            raise ApiError.conflict("租户编码已存在")
        s.execute(
            """INSERT INTO sys_tenant(id, tenant_code, tenant_name, isolation_mode)
               VALUES (%s, %s, %s, %s)""",
            (tenant_id, code, name, payload.get("isolation_mode", "SHARED")),
        )
        s.execute(
            """INSERT INTO sys_tenant_policy(tenant_id, isolation_level, rls_enabled, description)
               VALUES (%s, %s, TRUE, %s)""",
            (tenant_id, payload.get("isolation_level", "L1"), "新建租户默认 L1 隔离"),
        )
        for resource, quota in (("agent", 20), ("execution_per_day", 10000), ("storage_gb", 20)):
            s.execute(
                """INSERT INTO sys_tenant_quota(id, tenant_id, resource_type, quota)
                   VALUES (%s, %s, %s, %s)""",
                (new_id(), tenant_id, resource, quota),
            )
        record_audit(s, ctx, "tenant.create", "sys_tenant", tenant_id,
                     after={"tenant_code": code, "tenant_name": name})
    return ok(request, {"id": tenant_id, "tenant_code": code, "tenant_name": name})


@app.get("/api/v1/tenants/{tenant_id}")
def get_tenant(tenant_id: str, request: Request, ctx: dict = Depends(require("tenant:read"))):
    if tenant_id != ctx["tenant_id"] and "platform_admin" not in (ctx.get("roles") or []):
        raise ApiError.forbidden()
    with db.session(system=tenant_id != ctx["tenant_id"], tenant_id=tenant_id) as s:
        row = _load_tenant(s, tenant_id)
        if not row:
            raise ApiError.tenant_missing()
        policy = s.fetch_one("SELECT * FROM sys_tenant_policy WHERE tenant_id=%s", (tenant_id,))
        quotas = _quota_list(s, tenant_id)
        count = s.scalar("SELECT COUNT(1) FROM sys_tenant_member WHERE tenant_id=%s AND status='ACTIVE'",
                         (tenant_id,))
    return ok(request, tenant_json(row, policy, quotas, count))


@app.put("/api/v1/tenants/{tenant_id}")
def update_tenant(tenant_id: str, request: Request, payload: dict = Body(default=None),
                  ctx: dict = Depends(require("tenant:write"))):
    if tenant_id != ctx["tenant_id"] and "platform_admin" not in (ctx.get("roles") or []):
        raise ApiError.forbidden()
    payload = payload or {}
    with db.session(system=True) as s:
        row = _load_tenant(s, tenant_id)
        if not row:
            raise ApiError.tenant_missing()
        if payload.get("tenant_name"):
            s.execute("UPDATE sys_tenant SET tenant_name=%s, updated_at=NOW() WHERE id=%s",
                      (payload["tenant_name"], tenant_id))
        if payload.get("status"):
            s.execute("UPDATE sys_tenant SET status=%s, updated_at=NOW() WHERE id=%s",
                      (str(payload["status"]).upper(), tenant_id))
        record_audit(s, ctx, "tenant.update", "sys_tenant", tenant_id,
                     before={"tenant_name": row["tenant_name"], "status": row["status"]},
                     after=payload)
    return ok(request, {"updated": True})


@app.get("/api/v1/tenants/{tenant_id}/members")
def list_members(tenant_id: str, request: Request, ctx: dict = Depends(require("tenant:read"))):
    if tenant_id != ctx["tenant_id"] and "platform_admin" not in (ctx.get("roles") or []):
        raise ApiError.forbidden()
    with db.session(tenant_id=tenant_id) as s:
        rows = s.fetch_all("SELECT * FROM sys_tenant_member WHERE tenant_id=%s ORDER BY joined_at",
                           (tenant_id,))
    return ok(request, [{
        "id": str(r["id"]), "tenant_id": str(r["tenant_id"]), "user_id": str(r["user_id"]),
        "member_role": r["member_role"], "status": r["status"],
        "joined_at": r["joined_at"].isoformat() if r["joined_at"] else None,
    } for r in rows])


@app.post("/api/v1/tenants/{tenant_id}/members")
def add_member(tenant_id: str, request: Request, payload: dict = Body(default=None),
               ctx: dict = Depends(require("tenant:write"))):
    if tenant_id != ctx["tenant_id"] and "platform_admin" not in (ctx.get("roles") or []):
        raise ApiError.forbidden()
    payload = payload or {}
    user_id = as_uuid(payload.get("user_id"))
    if not user_id:
        raise ApiError.bad("user_id 不合法")
    role = str(payload.get("member_role") or "business_user")
    with db.session(tenant_id=tenant_id) as s:
        exists = s.fetch_one("SELECT 1 FROM sys_tenant_member WHERE tenant_id=%s AND user_id=%s",
                             (tenant_id, user_id))
        if exists:
            raise ApiError.conflict("该用户已是租户成员")
        member_id = new_id()
        s.execute(
            """INSERT INTO sys_tenant_member(id, tenant_id, user_id, member_role)
               VALUES (%s, %s, %s, %s)""",
            (member_id, tenant_id, user_id, role),
        )
        record_audit(s, ctx, "tenant.member.add", "sys_tenant_member", member_id,
                     after={"user_id": user_id, "member_role": role})
    return ok(request, {"id": member_id, "user_id": user_id, "member_role": role})


@app.delete("/api/v1/tenants/{tenant_id}/members/{member_id}")
def remove_member(tenant_id: str, member_id: str, request: Request,
                  ctx: dict = Depends(require("tenant:write"))):
    with db.session(tenant_id=tenant_id) as s:
        cur = s.execute(
            "UPDATE sys_tenant_member SET status='DISABLED' WHERE id=%s AND tenant_id=%s",
            (member_id, tenant_id),
        )
        if cur.rowcount == 0:
            raise ApiError.not_found("成员不存在")
        record_audit(s, ctx, "tenant.member.remove", "sys_tenant_member", member_id)
    return ok(request, {"removed": True})


@app.get("/api/v1/tenants/current/organizations")
def list_organizations(request: Request, ctx: dict = Depends(current_auth)):
    with db.session(tenant_id=ctx["tenant_id"]) as s:
        rows = s.fetch_all("SELECT * FROM sys_organization WHERE tenant_id=%s ORDER BY org_code",
                           (ctx["tenant_id"],))
    return ok(request, [{
        "id": str(r["id"]), "org_code": r["org_code"], "org_name": r["org_name"],
        "parent_id": str(r["parent_id"]) if r["parent_id"] else None, "status": r["status"],
    } for r in rows])


@app.post("/api/v1/tenants/current/organizations")
def create_organization(request: Request, payload: dict = Body(default=None),
                        ctx: dict = Depends(require("tenant:write"))):
    payload = payload or {}
    code = str(payload.get("org_code") or "").strip()
    name = str(payload.get("org_name") or "").strip()
    if not code or not name:
        raise ApiError.bad("org_code 与 org_name 必填")
    org_id = new_id()
    with db.session(tenant_id=ctx["tenant_id"]) as s:
        s.execute(
            """INSERT INTO sys_organization(id, tenant_id, org_code, org_name, parent_id)
               VALUES (%s, %s, %s, %s, %s)""",
            (org_id, ctx["tenant_id"], code, name, payload.get("parent_id")),
        )
        record_audit(s, ctx, "tenant.org.create", "sys_organization", org_id,
                     after={"org_code": code, "org_name": name})
    return ok(request, {"id": org_id, "org_code": code, "org_name": name})


@app.get("/api/v1/tenants/current/config")
def list_config(request: Request, ctx: dict = Depends(current_auth)):
    with db.session(tenant_id=ctx["tenant_id"]) as s:
        rows = s.fetch_all("SELECT * FROM sys_tenant_config WHERE tenant_id=%s ORDER BY config_key",
                           (ctx["tenant_id"],))
    return ok(request, [{"config_key": r["config_key"], "config_value": r["config_value"]} for r in rows])


@app.put("/api/v1/tenants/current/config/{config_key}")
def set_config(config_key: str, request: Request, payload: dict = Body(default=None),
               ctx: dict = Depends(require("tenant:write"))):
    import json
    value = (payload or {}).get("config_value")
    with db.session(tenant_id=ctx["tenant_id"]) as s:
        row = s.fetch_one("SELECT * FROM sys_tenant_config WHERE tenant_id=%s AND config_key=%s",
                          (ctx["tenant_id"], config_key))
        if row:
            s.execute(
                "UPDATE sys_tenant_config SET config_value=%s::jsonb, updated_at=NOW() WHERE id=%s",
                (json.dumps(value, ensure_ascii=False), row["id"]),
            )
        else:
            s.execute(
                """INSERT INTO sys_tenant_config(id, tenant_id, config_key, config_value)
                   VALUES (%s, %s, %s, %s::jsonb)""",
                (new_id(), ctx["tenant_id"], config_key, json.dumps(value, ensure_ascii=False)),
            )
        record_audit(s, ctx, "tenant.config.update", "sys_tenant_config", config_key, after={"value": value})
    return ok(request, {"config_key": config_key, "config_value": value})


@app.get("/api/v1/tenants/current/quotas")
def list_quotas(request: Request, ctx: dict = Depends(current_auth)):
    with db.session(tenant_id=ctx["tenant_id"]) as s:
        return ok(request, _quota_list(s, ctx["tenant_id"]))


# ------------------------------ 内部接口 ------------------------------
@app.get("/internal/users/{user_id}/memberships")
def internal_memberships(user_id: str, request: Request, _: bool = Depends(require_internal)):
    with db.session(system=True) as s:
        rows = s.fetch_all(
            """SELECT m.*, t.tenant_name, t.tenant_code, t.status AS tenant_status
               FROM sys_tenant_member m
               JOIN sys_tenant t ON t.id = m.tenant_id
               WHERE m.user_id=%s ORDER BY m.joined_at""",
            (user_id,),
        )
    return ok(request, [{
        "id": str(r["id"]), "tenant_id": str(r["tenant_id"]), "tenant_name": r["tenant_name"],
        "tenant_code": r["tenant_code"], "member_role": r["member_role"],
        "status": r["status"] if r["tenant_status"] == "ACTIVE" else "INACTIVE",
    } for r in rows])


@app.get("/internal/tenants/{tenant_id}")
def internal_tenant(tenant_id: str, request: Request, _: bool = Depends(require_internal)):
    with db.session(system=True) as s:
        row = _load_tenant(s, tenant_id)
        if not row:
            raise ApiError.tenant_missing()
        policy = s.fetch_one("SELECT * FROM sys_tenant_policy WHERE tenant_id=%s", (tenant_id,))
    return ok(request, tenant_json(row, policy))


@app.get("/internal/tenants/{tenant_id}/members")
def internal_members(tenant_id: str, request: Request, _: bool = Depends(require_internal)):
    with db.session(system=True) as s:
        rows = s.fetch_all("SELECT * FROM sys_tenant_member WHERE tenant_id=%s", (tenant_id,))
    return ok(request, [{
        "user_id": str(r["user_id"]), "member_role": r["member_role"], "status": r["status"],
    } for r in rows])
