"""OpenAPI 3.1 契约：聚合各微服务规范，统一安全方案与错误响应。"""
import copy
import importlib
import json
from pathlib import Path

HTTP_METHODS = {"get", "post", "put", "delete", "patch"}

SERVICES = {
    "iam": ("services.iam.main", "身份认证：Token 签发/刷新、注销、当前身份"),
    "user": ("services.user.main", "用户中心：用户档案、状态与成员关系"),
    "tenant": ("services.tenant.main", "租户中心：租户、成员、配置与配额"),
    "file": ("services.file.main", "文件服务：上传授权、元数据与下载"),
    "notification": ("services.notification.main", "通知服务：站内通知、模板与投递记录"),
    "audit": ("services.audit.main", "审计服务：操作审计事件写入与检索"),
    "agent-registry": ("services.agent_registry.main", "Agent 注册：定义、版本、模型/Skill/插件"),
    "agent-lifecycle": ("services.agent_lifecycle.main", "Agent 生命周期：提交、审批、发布、下线"),
    "agent-execution": ("services.agent_execution.main", "AEP 统一执行入口：执行、SSE、路由"),
    "agentops": ("services.agentops.main", "AgentOps：执行监控、用量、成本与告警"),
    "release-manager": ("services.release_manager.main", "发布管理：灰度规则、流量路由与回滚"),
}

ERROR_ENVELOPE = {
    "type": "object",
    "required": ["code", "message", "trace_id"],
    "properties": {
        "code": {"type": "string", "description": "统一错误码，如 AUTH_001 / TENANT_003"},
        "message": {"type": "string"},
        "data": {"description": "错误上下文，通常为 null 或校验明细"},
        "trace_id": {"type": "string"},
    },
}

SUCCESS_ENVELOPE = {
    "type": "object",
    "required": ["code", "message", "data", "trace_id"],
    "properties": {
        "code": {"type": "string", "example": "SUCCESS"},
        "message": {"type": "string", "example": "success"},
        "data": {"description": "业务数据，结构由具体接口定义"},
        "trace_id": {"type": "string"},
    },
}

_SECURITY_SCHEME = {
    "BearerAuth": {"type": "http", "scheme": "bearer", "bearerFormat": "JWT",
                   "description": "IAM 签发的 Access Token"},
    "InternalToken": {"type": "apiKey", "in": "header", "name": "x-internal-token",
                      "description": "服务间内部调用凭证，仅用于 /internal/* 接口"},
}

_OPEN_METHODS = {"/api/v1/iam/token", "/api/v1/iam/token/refresh"}


def _enrich(name: str, description: str, spec: dict) -> dict:
    spec.setdefault("info", {})
    spec["info"]["title"] = f"EAP {name} API"
    spec["info"]["description"] = description
    spec["servers"] = [{"url": "http://localhost:3000", "description": "API Gateway"}]
    spec["tags"] = [{"name": name, "description": description}]

    components = spec.setdefault("components", {})
    components.setdefault("securitySchemes", {}).update(_SECURITY_SCHEME)
    schemas = components.setdefault("schemas", {})
    schemas["ErrorEnvelope"] = ERROR_ENVELOPE
    schemas["SuccessEnvelope"] = SUCCESS_ENVELOPE

    for path, operations in (spec.get("paths") or {}).items():
        if not path.startswith("/api/"):
            continue
        for method, operation in operations.items():
            if method not in HTTP_METHODS:
                continue
            operation.setdefault("tags", [name])
            if path in _OPEN_METHODS:
                operation["security"] = []
            else:
                operation.setdefault("security", [{"BearerAuth": []}])
            responses = operation.setdefault("responses", {})
            for code, text in (("400", "请求参数不合法"), ("401", "未认证或凭证失效"),
                               ("403", "无权限或租户越权")):
                responses.setdefault(code, {
                    "description": text,
                    "content": {"application/json": {
                        "schema": {"$ref": "#/components/schemas/ErrorEnvelope"}}},
                })
    return spec


def load_service_spec(name: str) -> dict:
    module_name, description = SERVICES[name]
    module = importlib.import_module(module_name)
    return _enrich(name, description, copy.deepcopy(module.app.openapi()))


_merged_cache = None


def merged_spec() -> dict:
    """聚合全平台 API 契约（仅 /api/*，不含内部接口）。"""
    global _merged_cache
    if _merged_cache is not None:
        return _merged_cache
    merged = {
        "openapi": "3.1.0",
        "info": {
            "title": "EAP Agent 管理平台 API",
            "version": "1.0.0",
            "description": "微服务 + 双引擎 + 统一运营管理。统一响应结构 "
                           "{code,message,data,trace_id}；租户由服务端可信上下文确定。",
        },
        "servers": [{"url": "http://localhost:3000", "description": "API Gateway"}],
        "tags": [],
        "paths": {},
        "components": {"schemas": {}, "securitySchemes": dict(_SECURITY_SCHEME)},
    }
    for name in SERVICES:
        spec = load_service_spec(name)
        merged["tags"].extend(spec.get("tags") or [])
        for path, operations in (spec.get("paths") or {}).items():
            if not path.startswith("/api/"):
                continue
            merged["paths"].setdefault(path, {}).update(operations)
        for schema_name, schema in (spec.get("components", {}).get("schemas") or {}).items():
            merged["components"]["schemas"].setdefault(schema_name, schema)
    merged["components"]["schemas"].setdefault("ErrorEnvelope", ERROR_ENVELOPE)
    merged["components"]["schemas"].setdefault("SuccessEnvelope", SUCCESS_ENVELOPE)
    _merged_cache = merged
    return merged


def dump_specs(directory: str) -> list:
    """导出各服务契约与聚合契约，返回写入的文件路径。"""
    import yaml

    target = Path(directory)
    target.mkdir(parents=True, exist_ok=True)
    written = []
    for name in SERVICES:
        path = target / f"{name}.yaml"
        path.write_text(yaml.safe_dump(load_service_spec(name), allow_unicode=True, sort_keys=False),
                        encoding="utf-8")
        written.append(str(path))
    merged_path = target / "eap-platform.yaml"
    merged_path.write_text(yaml.safe_dump(merged_spec(), allow_unicode=True, sort_keys=False),
                           encoding="utf-8")
    written.append(str(merged_path))
    json_path = target / "eap-platform.json"
    json_path.write_text(json.dumps(merged_spec(), ensure_ascii=False, indent=2), encoding="utf-8")
    written.append(str(json_path))
    return written
