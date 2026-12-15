"""审计事件辅助：业务动作写入 Outbox，由 Worker 投递到审计服务。"""
from .outbox import enqueue


def record_audit(session, ctx, action: str, resource_type: str, resource_id: str,
                 result: str = "SUCCESS", before=None, after=None, request=None):
    tenant_id = (ctx or {}).get("tenant_id", "")
    payload = {
        "tenant_id": tenant_id,
        "user_id": (ctx or {}).get("user_id"),
        "username": (ctx or {}).get("username", "system"),
        "app_id": (ctx or {}).get("app_id", ""),
        "action": action,
        "resource_type": resource_type,
        "resource_id": str(resource_id or ""),
        "result": result,
        "source_ip": (request.headers.get("x-forwarded-for") if request else "") or "",
        "trace_id": (getattr(request.state, "trace_id", "") if request else ""),
        "before_data": before,
        "after_data": after,
    }
    enqueue(session, "audit", str(resource_id or ""), tenant_id, "audit.record", payload)
