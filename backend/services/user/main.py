"""User 用户服务：用户档案、状态与生命周期。用户不归属单一租户。"""
import os
import sys

sys.path.insert(0, os.path.dirname(os.path.dirname(os.path.dirname(os.path.abspath(__file__)))))

from fastapi import Body, Depends, Query, Request

from eap_platform import (ApiError, PgDb, current_auth, new_id, now_iso, ok, page_result,
                          paging, require, require_internal, stable_uuid)
from eap_platform.app import create_app
from eap_platform.audit import record_audit
from eap_platform.rbac import role_label

db = PgDb("user")

DEMO_USERS = [
    ("admin", "平台管理员", "platform_admin"),
    ("pm", "林产品", "agent_pm"),
    ("dev", "陈开发", "agent_dev"),
    ("qa", "周测试", "agent_qa"),
    ("release", "赵发布", "release_manager"),
    ("user", "王业务", "business_user"),
    ("auditor", "刘审计", "auditor"),
]


def seed():
    with db.session(system=True) as s:
        if s.scalar("SELECT COUNT(1) FROM sys_user") > 0:
            return
        for index, (username, display, _role) in enumerate(DEMO_USERS):
            s.execute(
                """INSERT INTO sys_user(id, username, display_name, email, phone, status, created_at)
                   VALUES (%s, %s, %s, %s, %s, 'ACTIVE', NOW() - (%s || ' days')::interval)""",
                (stable_uuid("user", username), username, display, f"{username}@xingchi.com",
                 f"1380000{index:04d}", 55 - index),
            )


app = create_app("user", db, seed=seed, outbox=True)


def user_json(row: dict) -> dict:
    return {
        "id": str(row["id"]),
        "username": row.get("username"),
        "display_name": row.get("display_name"),
        "email": row.get("email"),
        "phone": row.get("phone"),
        "avatar_url": row.get("avatar_url"),
        "language": row.get("language"),
        "timezone": row.get("timezone"),
        "status": row.get("status"),
        "created_at": row["created_at"].isoformat() if row.get("created_at") else None,
        "updated_at": row["updated_at"].isoformat() if row.get("updated_at") else None,
    }


@app.get("/api/v1/users/me")
def me(request: Request, ctx: dict = Depends(current_auth)):
    with db.session(system=True) as s:
        row = s.fetch_one("SELECT * FROM sys_user WHERE id=%s", (ctx["user_id"],))
    if not row:
        raise ApiError.not_found("用户不存在")
    return ok(request, {**user_json(row), "roles": ctx["roles"], "role_name": role_label(ctx["role_code"])})


@app.get("/api/v1/users")
def list_users(request: Request, page: int = 1, page_size: int = 20,
               keyword: str = "", status: str = "", dept: str = "",
               ctx: dict = Depends(require("user:read"))):
    page, page_size, offset = paging(page, page_size)
    where = ["deleted_at IS NULL"]
    args = []
    if keyword:
        where.append("(username ILIKE %s OR display_name ILIKE %s OR email ILIKE %s)")
        args += [f"%{keyword}%"] * 3
    if status:
        where.append("status=%s")
        args.append(status.upper())
    clause = " AND ".join(where)
    with db.session(system=True) as s:
        total = s.scalar(f"SELECT COUNT(1) FROM sys_user WHERE {clause}", tuple(args))
        rows = s.fetch_all(
            f"SELECT * FROM sys_user WHERE {clause} ORDER BY created_at LIMIT %s OFFSET %s",
            tuple(args + [page_size, offset]),
        )
    return page_result(request, [user_json(r) for r in rows], total, page, page_size)


@app.get("/api/v1/users/{user_id}")
def get_user(user_id: str, request: Request, ctx: dict = Depends(current_auth)):
    if user_id not in (ctx["user_id"], "me") and "user:read" not in (ctx.get("permissions") or []) and "*" not in (ctx.get("permissions") or []):
        raise ApiError.forbidden()
    target = ctx["user_id"] if user_id == "me" else user_id
    with db.session(system=True) as s:
        row = s.fetch_one("SELECT * FROM sys_user WHERE id=%s AND deleted_at IS NULL", (target,))
    if not row:
        raise ApiError.not_found("用户不存在")
    return ok(request, user_json(row))


@app.post("/api/v1/users")
def create_user(request: Request, payload: dict = Body(default=None),
                ctx: dict = Depends(require("user:write"))):
    payload = payload or {}
    username = str(payload.get("username") or "").strip()
    display_name = str(payload.get("display_name") or "").strip()
    if not username or not display_name:
        raise ApiError.bad("username 与 display_name 必填")
    user_id = new_id()
    with db.session(system=True) as s:
        exists = s.fetch_one("SELECT 1 FROM sys_user WHERE username=%s AND deleted_at IS NULL", (username,))
        if exists:
            raise ApiError.conflict("用户名已存在")
        s.execute(
            """INSERT INTO sys_user(id, username, display_name, email, phone, avatar_url, language, timezone, status)
               VALUES (%s, %s, %s, %s, %s, %s, %s, %s, 'ACTIVE')""",
            (user_id, username, display_name, payload.get("email"), payload.get("phone"),
             payload.get("avatar_url"), payload.get("language", "zh-CN"),
             payload.get("timezone", "Asia/Shanghai")),
        )
        from eap_platform.outbox import enqueue
        enqueue(s, "user", user_id, None, "audit.record", {
            "tenant_id": None, "user_id": ctx["user_id"], "username": ctx["username"],
            "action": "user.create", "resource_type": "sys_user", "resource_id": user_id,
            "result": "SUCCESS", "after_data": {"username": username, "display_name": display_name},
        })
    return ok(request, {"id": user_id, "username": username, "display_name": display_name})


@app.put("/api/v1/users/{user_id}")
def update_user(user_id: str, request: Request, payload: dict = Body(default=None),
                ctx: dict = Depends(require("user:write"))):
    payload = payload or {}
    fields = {"display_name": "display_name", "email": "email", "phone": "phone",
              "avatar_url": "avatar_url", "language": "language", "timezone": "timezone"}
    updates = {col: payload[key] for key, col in fields.items() if key in payload}
    if not updates:
        raise ApiError.bad("没有可更新字段")
    with db.session(system=True) as s:
        row = s.fetch_one("SELECT * FROM sys_user WHERE id=%s AND deleted_at IS NULL", (user_id,))
        if not row:
            raise ApiError.not_found("用户不存在")
        assignments = ", ".join(f"{col}=%s" for col in updates)
        s.execute(f"UPDATE sys_user SET {assignments}, updated_at=NOW() WHERE id=%s",
                  tuple(list(updates.values()) + [user_id]))
        record_audit(s, ctx, "user.update", "sys_user", user_id, before=user_json(row),
                     after=updates)
    return ok(request, {"updated": True})


@app.post("/api/v1/users/{user_id}/status")
def change_status(user_id: str, request: Request, payload: dict = Body(default=None),
                  ctx: dict = Depends(require("user:write"))):
    status = str((payload or {}).get("status") or "").upper()
    if status not in ("ACTIVE", "DISABLED"):
        raise ApiError.bad("status 仅支持 ACTIVE / DISABLED")
    with db.session(system=True) as s:
        cur = s.execute("UPDATE sys_user SET status=%s, updated_at=NOW() WHERE id=%s AND deleted_at IS NULL",
                        (status, user_id))
        if cur.rowcount == 0:
            raise ApiError.not_found("用户不存在")
        record_audit(s, ctx, "user.status", "sys_user", user_id, after={"status": status})
    return ok(request, {"id": user_id, "status": status})


@app.delete("/api/v1/users/{user_id}")
def delete_user(user_id: str, request: Request, ctx: dict = Depends(require("user:write"))):
    with db.session(system=True) as s:
        cur = s.execute(
            "UPDATE sys_user SET status='DELETED', deleted_at=NOW(), updated_at=NOW() WHERE id=%s",
            (user_id,),
        )
        if cur.rowcount == 0:
            raise ApiError.not_found("用户不存在")
        record_audit(s, ctx, "user.delete", "sys_user", user_id)
    return ok(request, {"deleted": True})


# ------------------------------ 内部接口 ------------------------------
@app.get("/internal/users/{user_id}")
def internal_user(user_id: str, request: Request, _: bool = Depends(require_internal)):
    with db.session(system=True) as s:
        row = s.fetch_one("SELECT * FROM sys_user WHERE id=%s AND deleted_at IS NULL", (user_id,))
    if not row:
        raise ApiError.not_found("用户不存在")
    return ok(request, user_json(row))


@app.get("/internal/users")
def internal_batch_users(request: Request, ids: str = Query(default=""),
                         _: bool = Depends(require_internal)):
    user_ids = [i for i in ids.split(",") if i]
    if not user_ids:
        return ok(request, [])
    with db.session(system=True) as s:
        rows = s.fetch_all("SELECT * FROM sys_user WHERE id = ANY(%s::uuid[])", (user_ids,))
    return ok(request, [user_json(r) for r in rows])
