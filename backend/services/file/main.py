"""File 文件服务：元数据入库、签名直传、临时授权下载与生命周期管理。"""
import hashlib
import hmac
import os
import sys
import time
from pathlib import Path

sys.path.insert(0, os.path.dirname(os.path.dirname(os.path.dirname(os.path.abspath(__file__)))))

from fastapi import Body, Depends, Query, Request
from fastapi.responses import FileResponse

from eap_platform import (ApiError, PgDb, config, current_auth, new_id, ok, page_result, paging,
                          require)
from eap_platform.app import create_app
from eap_platform.audit import record_audit

db = PgDb("file")
STORAGE_DIR = Path(os.getenv("EAP_FILE_DIR", str(Path(__file__).resolve().parents[3] / "data" / "files")))
MAX_FILE_BYTES = int(os.getenv("EAP_FILE_MAX_BYTES", str(20 * 1024 * 1024)))


def seed():
    STORAGE_DIR.mkdir(parents=True, exist_ok=True)


app = create_app("file", db, seed=seed, outbox=True)


def _sign(file_id: str, action: str, expires: int) -> str:
    raw = f"{file_id}:{action}:{expires}"
    digest = hmac.new(config.jwt_secret().encode(), raw.encode(), hashlib.sha256).hexdigest()
    return f"{expires}.{digest}"


def _verify(file_id: str, action: str, token: str):
    try:
        expires_raw, signature = (token or "").split(".", 1)
        expires = int(expires_raw)
    except (ValueError, AttributeError):
        raise ApiError.forbidden("文件授权签名无效")
    if expires < int(time.time()):
        raise ApiError.forbidden("文件授权已过期")
    expected = hmac.new(config.jwt_secret().encode(), f"{file_id}:{action}:{expires}".encode(),
                        hashlib.sha256).hexdigest()
    if not hmac.compare_digest(expected, signature):
        raise ApiError.forbidden("文件授权签名无效")


def _signed_url(file_id: str, action: str, ttl: int = 600) -> str:
    expires = int(time.time()) + ttl
    token = _sign(file_id, action, expires)
    if action == "read":
        return f"/api/v1/files/{file_id}/content?token={token}"
    return f"/api/v1/files/{file_id}/content?token={token}"


def file_json(row: dict) -> dict:
    return {
        "id": str(row["id"]),
        "file_name": row["file_name"],
        "content_type": row["content_type"],
        "size_bytes": int(row["size_bytes"] or 0),
        "sha256": row["sha256"],
        "storage_backend": row["storage_backend"],
        "status": row["status"],
        "uploaded_by": str(row["uploaded_by"]) if row["uploaded_by"] else None,
        "created_at": row["created_at"].isoformat() if row.get("created_at") else None,
    }


@app.post("/api/v1/files/presign")
def presign(request: Request, payload: dict = Body(default=None),
            ctx: dict = Depends(require("file:write"))):
    payload = payload or {}
    file_name = str(payload.get("file_name") or "").strip()
    if not file_name:
        raise ApiError.bad("file_name 必填")
    file_id = new_id()
    tenant_id = ctx["tenant_id"]
    storage_key = f"{tenant_id}/{file_id}/{file_name}"
    with db.session(tenant_id=tenant_id) as s:
        s.execute(
            """INSERT INTO file_object
                   (id, tenant_id, file_name, content_type, size_bytes, storage_backend, storage_key,
                    status, uploaded_by)
               VALUES (%s, %s, %s, %s, 0, 'LOCAL', %s, 'PENDING', %s)""",
            (file_id, tenant_id, file_name, payload.get("content_type"), storage_key, ctx["user_id"]),
        )
    return ok(request, {
        "file_id": file_id,
        "upload_url": _signed_url(file_id, "write"),
        "method": "PUT",
        "expires_in": 600,
        "storage_key": storage_key,
    })


@app.put("/api/v1/files/{file_id}/content")
async def upload_content(file_id: str, request: Request, token: str = Query(default="")):
    _verify(file_id, "write", token)
    body = await request.body()
    if len(body) > MAX_FILE_BYTES:
        raise ApiError.bad("文件超过大小限制")
    with db.session(system=True) as s:
        row = s.fetch_one("SELECT * FROM file_object WHERE id=%s", (file_id,))
    if not row:
        raise ApiError.not_found("文件不存在")
    path = STORAGE_DIR / row["storage_key"]
    path.parent.mkdir(parents=True, exist_ok=True)
    path.write_bytes(body)
    digest = hashlib.sha256(body).hexdigest()
    with db.session(tenant_id=str(row["tenant_id"])) as s:
        s.execute(
            """UPDATE file_object SET size_bytes=%s, sha256=%s, status='ACTIVE', updated_at=NOW()
               WHERE id=%s""",
            (len(body), digest, file_id),
        )
        s.execute(
            """INSERT INTO file_access_log(id, tenant_id, file_id, user_id, action, ip)
               VALUES (%s, %s, %s, NULL, 'UPLOAD', %s)""",
            (new_id(), row["tenant_id"], file_id, request.client.host if request.client else ""),
        )
        record_audit(s, {"tenant_id": str(row["tenant_id"]), "user_id": row["uploaded_by"]},
                     "file.upload", "file_object", file_id, after={"size": len(body)})
    return ok(request, {"file_id": file_id, "size_bytes": len(body), "sha256": digest, "status": "ACTIVE"})


@app.get("/api/v1/files")
def list_files(request: Request, page: int = 1, page_size: int = 20,
               keyword: str = "", ctx: dict = Depends(require("file:read"))):
    page, page_size, offset = paging(page, page_size)
    clause = "tenant_id=%s AND deleted_at IS NULL"
    args = [ctx["tenant_id"]]
    if keyword:
        clause += " AND file_name ILIKE %s"
        args.append(f"%{keyword}%")
    with db.session(tenant_id=ctx["tenant_id"]) as s:
        total = s.scalar(f"SELECT COUNT(1) FROM file_object WHERE {clause}", tuple(args))
        rows = s.fetch_all(
            f"SELECT * FROM file_object WHERE {clause} ORDER BY created_at DESC LIMIT %s OFFSET %s",
            tuple(args + [page_size, offset]),
        )
    return page_result(request, [file_json(r) for r in rows], total, page, page_size)


@app.get("/api/v1/files/{file_id}")
def get_file(file_id: str, request: Request, ctx: dict = Depends(require("file:read"))):
    with db.session(tenant_id=ctx["tenant_id"]) as s:
        row = s.fetch_one("SELECT * FROM file_object WHERE id=%s AND deleted_at IS NULL", (file_id,))
    if not row:
        raise ApiError.not_found("文件不存在")
    return ok(request, file_json(row))


@app.get("/api/v1/files/{file_id}/download")
def download_url(file_id: str, request: Request, ctx: dict = Depends(require("file:read"))):
    with db.session(tenant_id=ctx["tenant_id"]) as s:
        row = s.fetch_one("SELECT * FROM file_object WHERE id=%s AND deleted_at IS NULL", (file_id,))
        if not row:
            raise ApiError.not_found("文件不存在")
        s.execute(
            """INSERT INTO file_access_log(id, tenant_id, file_id, user_id, action, ip)
               VALUES (%s, %s, %s, %s, 'DOWNLOAD', %s)""",
            (new_id(), ctx["tenant_id"], file_id, ctx["user_id"],
             request.client.host if request.client else ""),
        )
    return ok(request, {"url": _signed_url(file_id, "read"), "expires_in": 600})


@app.get("/api/v1/files/{file_id}/content")
def read_content(file_id: str, token: str = Query(default="")):
    _verify(file_id, "read", token)
    with db.session(system=True) as s:
        row = s.fetch_one("SELECT * FROM file_object WHERE id=%s AND deleted_at IS NULL", (file_id,))
    if not row:
        raise ApiError.not_found("文件不存在")
    path = STORAGE_DIR / row["storage_key"]
    if not path.exists():
        raise ApiError.not_found("文件实体不存在")
    return FileResponse(path, media_type=row["content_type"] or "application/octet-stream",
                        filename=row["file_name"])


@app.delete("/api/v1/files/{file_id}")
def delete_file(file_id: str, request: Request, ctx: dict = Depends(require("file:write"))):
    with db.session(tenant_id=ctx["tenant_id"]) as s:
        row = s.fetch_one("SELECT * FROM file_object WHERE id=%s AND deleted_at IS NULL", (file_id,))
        if not row:
            raise ApiError.not_found("文件不存在")
        s.execute("UPDATE file_object SET status='DELETED', deleted_at=NOW() WHERE id=%s", (file_id,))
        record_audit(s, ctx, "file.delete", "file_object", file_id)
    path = STORAGE_DIR / row["storage_key"]
    if path.exists():
        path.unlink(missing_ok=True)
    return ok(request, {"deleted": True})

