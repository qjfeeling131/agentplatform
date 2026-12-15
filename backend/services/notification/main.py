"""Notification 通知服务：模板、发送、渠道适配、投递记录与失败重试。"""
import os
import re
import sys

sys.path.insert(0, os.path.dirname(os.path.dirname(os.path.dirname(os.path.abspath(__file__)))))

from fastapi import Body, Depends, Request

from eap_platform import (ApiError, PgDb, current_auth, new_id, ok, page_result, paging,
                          require, stable_uuid)
from eap_platform.app import create_app
from eap_platform.audit import record_audit

db = PgDb("notification")


def seed():
    tenant_id = stable_uuid("tenant", "xingchi")
    with db.session(system=True) as s:
        if s.scalar("SELECT COUNT(1) FROM notification_template") > 0:
            return
        templates = [
            ("agent.published", "IN_APP", "Agent 已发布", "Agent「{{agent_name}}」已发布到租户空间。"),
            ("execution.failed", "IN_APP", "Agent 执行失败", "执行 {{execution_id}} 失败：{{error}}"),
            ("release.approved", "EMAIL", "发布审批通过", "版本 {{version}} 的发布申请已审批通过。"),
        ]
        for code, channel, subject, body in templates:
            s.execute(
                """INSERT INTO notification_template
                       (id, tenant_id, template_code, channel, subject, body)
                   VALUES (%s, %s, %s, %s, %s, %s)""",
                (new_id(), tenant_id, code, channel, subject, body),
            )


app = create_app("notification", db, seed=seed, outbox=True)


def _render(template: str, variables: dict) -> str:
    def replace(match):
        return str((variables or {}).get(match.group(1), ""))
    return re.sub(r"\{\{\s*(\w+)\s*\}\}", replace, template or "")


def _deliver(s, message: dict) -> tuple:
    channel = message["channel"]
    if channel == "IN_APP":
        return True, "站内消息已投递"
    if channel == "EMAIL":
        print(f"[notification][email] to={message['recipient']} subject={message['subject']}", flush=True)
        return True, "邮件已进入发送队列（本地模拟投递）"
    if channel == "SMS":
        print(f"[notification][sms] to={message['recipient']}", flush=True)
        return True, "短信已进入发送队列（本地模拟投递）"
    if channel == "WEBHOOK":
        from eap_platform import client
        try:
            client.post(message["recipient"], {"subject": message["subject"], "body": message["body"]})
            return True, "Webhook 投递成功"
        except ApiError as exc:
            return False, exc.message
    return False, f"不支持的渠道：{channel}"


@app.post("/api/v1/notifications/send")
def send_notification(request: Request, payload: dict = Body(default=None),
                      ctx: dict = Depends(require("notification:send"))):
    payload = payload or {}
    channel = str(payload.get("channel") or "IN_APP").upper()
    template_code = payload.get("template_code")
    variables = payload.get("variables") or {}
    subject = payload.get("subject")
    body = payload.get("body")
    with db.session(tenant_id=ctx["tenant_id"]) as s:
        if template_code:
            template = s.fetch_one(
                "SELECT * FROM notification_template WHERE tenant_id=%s AND template_code=%s",
                (ctx["tenant_id"], template_code),
            )
            if not template:
                raise ApiError.not_found("通知模板不存在")
            channel = template["channel"]
            subject = subject or _render(template["subject"], variables)
            body = _render(template["body"], variables)
        if not body:
            raise ApiError.bad("body 或 template_code 至少提供一个")
        message_id = new_id()
        message = {
            "id": message_id, "tenant_id": ctx["tenant_id"], "channel": channel,
            "recipient": payload.get("recipient"), "subject": subject, "body": body,
        }
        s.execute(
            """INSERT INTO notification_message
                   (id, tenant_id, template_code, channel, recipient, subject, body, status, created_by)
               VALUES (%s, %s, %s, %s, %s, %s, %s, 'PENDING', %s)""",
            (message_id, ctx["tenant_id"], template_code, channel, message["recipient"],
             subject, body, ctx["user_id"]),
        )
        success, detail = _deliver(s, message)
        s.execute(
            """UPDATE notification_message SET status=%s, sent_at=CASE WHEN %s THEN NOW() ELSE NULL END,
                   error_message=%s WHERE id=%s""",
            ("SENT" if success else "FAILED", success, None if success else detail, message_id),
        )
        s.execute(
            """INSERT INTO notification_delivery(id, tenant_id, message_id, channel, attempt, result, detail)
               VALUES (%s, %s, %s, %s, 1, %s, %s)""",
            (new_id(), ctx["tenant_id"], message_id, channel, "SUCCESS" if success else "FAILED", detail),
        )
        record_audit(s, ctx, "notification.send", "notification_message", message_id,
                     after={"channel": channel, "status": "SENT" if success else "FAILED"})
    if not success:
        raise ApiError("UPSTREAM_001", f"通知投递失败：{detail}")
    return ok(request, {"id": message_id, "channel": channel, "status": "SENT"})


@app.get("/api/v1/notifications/messages")
def list_messages(request: Request, page: int = 1, page_size: int = 20,
                  channel: str = "", status: str = "",
                  ctx: dict = Depends(require("notification:send"))):
    page, page_size, offset = paging(page, page_size)
    clause = "tenant_id=%s"
    args = [ctx["tenant_id"]]
    if channel:
        clause += " AND channel=%s"
        args.append(channel.upper())
    if status:
        clause += " AND status=%s"
        args.append(status.upper())
    with db.session(tenant_id=ctx["tenant_id"]) as s:
        total = s.scalar(f"SELECT COUNT(1) FROM notification_message WHERE {clause}", tuple(args))
        rows = s.fetch_all(
            f"SELECT * FROM notification_message WHERE {clause} ORDER BY created_at DESC LIMIT %s OFFSET %s",
            tuple(args + [page_size, offset]),
        )
    return page_result(request, [{
        "id": str(r["id"]), "channel": r["channel"], "recipient": r["recipient"],
        "subject": r["subject"], "body": r["body"], "status": r["status"],
        "retry_count": r["retry_count"], "error_message": r["error_message"],
        "created_at": r["created_at"].isoformat() if r["created_at"] else None,
        "sent_at": r["sent_at"].isoformat() if r["sent_at"] else None,
    } for r in rows], total, page, page_size)


@app.post("/api/v1/notifications/messages/{message_id}/retry")
def retry_message(message_id: str, request: Request, ctx: dict = Depends(require("notification:send"))):
    with db.session(tenant_id=ctx["tenant_id"]) as s:
        row = s.fetch_one("SELECT * FROM notification_message WHERE id=%s", (message_id,))
        if not row:
            raise ApiError.not_found("消息不存在")
        message = {k: row[k] for k in ("id", "tenant_id", "channel", "recipient", "subject", "body")}
        success, detail = _deliver(s, message)
        s.execute(
            """UPDATE notification_message
               SET status=%s, retry_count=retry_count+1, error_message=%s,
                   sent_at=CASE WHEN %s THEN NOW() ELSE sent_at END
               WHERE id=%s""",
            ("SENT" if success else "FAILED", None if success else detail, success, message_id),
        )
        s.execute(
            """INSERT INTO notification_delivery(id, tenant_id, message_id, channel, attempt, result, detail)
               VALUES (%s, %s, %s, %s, %s, %s, %s)""",
            (new_id(), ctx["tenant_id"], message_id, row["channel"], int(row["retry_count"]) + 2,
             "SUCCESS" if success else "FAILED", detail),
        )
    return ok(request, {"id": message_id, "status": "SENT" if success else "FAILED", "detail": detail})


@app.get("/api/v1/notifications/templates")
def list_templates(request: Request, ctx: dict = Depends(current_auth)):
    with db.session(tenant_id=ctx["tenant_id"]) as s:
        rows = s.fetch_all("SELECT * FROM notification_template ORDER BY template_code")
    return ok(request, [{
        "id": str(r["id"]), "template_code": r["template_code"], "channel": r["channel"],
        "subject": r["subject"], "body": r["body"], "status": r["status"],
    } for r in rows])


@app.post("/api/v1/notifications/templates")
def create_template(request: Request, payload: dict = Body(default=None),
                    ctx: dict = Depends(require("notification:send"))):
    payload = payload or {}
    code = str(payload.get("template_code") or "").strip()
    body = str(payload.get("body") or "").strip()
    if not code or not body:
        raise ApiError.bad("template_code 与 body 必填")
    template_id = new_id()
    with db.session(tenant_id=ctx["tenant_id"]) as s:
        if s.fetch_one("SELECT 1 FROM notification_template WHERE tenant_id=%s AND template_code=%s",
                       (ctx["tenant_id"], code)):
            raise ApiError.conflict("模板已存在")
        s.execute(
            """INSERT INTO notification_template(id, tenant_id, template_code, channel, subject, body)
               VALUES (%s, %s, %s, %s, %s, %s)""",
            (template_id, ctx["tenant_id"], code, str(payload.get("channel") or "IN_APP").upper(),
             payload.get("subject"), body),
        )
        record_audit(s, ctx, "notification.template.create", "notification_template", template_id,
                     after={"template_code": code})
    return ok(request, {"id": template_id, "template_code": code})


@app.get("/api/v1/notifications/stats")
def notification_stats(request: Request, ctx: dict = Depends(current_auth)):
    with db.session(tenant_id=ctx["tenant_id"]) as s:
        rows = s.fetch_all(
            """SELECT channel, status, COUNT(1) AS total FROM notification_message
               WHERE tenant_id=%s GROUP BY channel, status""",
            (ctx["tenant_id"],),
        )
    return ok(request, [{"channel": r["channel"], "status": r["status"], "total": int(r["total"])}
                        for r in rows])
