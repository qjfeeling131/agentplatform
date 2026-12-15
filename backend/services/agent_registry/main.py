"""Agent Registry：统一 Agent 定义、版本、模型/Skill/插件/知识库注册与校验。"""
import os
import sys

sys.path.insert(0, os.path.dirname(os.path.dirname(os.path.dirname(os.path.abspath(__file__)))))

from fastapi import Body, Depends, Header, Request

from eap_platform import (ApiError, PgDb, current_auth, new_id, ok, page_result, paging,
                          require, require_internal, stable_uuid, version_bump, now_iso)
from eap_platform.app import create_app
from eap_platform.audit import record_audit
from eap_platform.outbox import enqueue

db = PgDb("agent-registry")

TENANT_ID = stable_uuid("tenant", "xingchi")
ENGINES = ("DSH", "LANGGRAPH")
ENGINE_ALIASES = {"DSH": "DSH", "LANGGRAPH": "LANGGRAPH", "LANG_GRAPH": "LANGGRAPH"}


def _agent_id(code: str) -> str:
    return stable_uuid("agent", code)


def _version_id(code: str, version: str) -> str:
    return stable_uuid("agent-version", code, version)


def seed():
    with db.session(system=True) as s:
        if s.scalar("SELECT COUNT(1) FROM agent_definition") > 0:
            return
        for provider, model, api_base in (
            ("deepseek", "deepseek-chat", "https://api.deepseek.com"),
            ("dashscope", "qwen-max", "https://dashscope.aliyuncs.com"),
            ("openai", "gpt-4o", "https://api.openai.com"),
        ):
            s.execute(
                """INSERT INTO model_registry(id, tenant_id, provider, model_name, api_base, config)
                   VALUES (%s, %s, %s, %s, %s, '{}'::jsonb)""",
                (stable_uuid("model", provider, model), TENANT_ID, provider, model, api_base),
            )
        for code, name, desc in (
            ("order_query", "订单查询", "查询订单状态与物流信息"),
            ("ticket_lookup", "工单检索", "检索售后工单与处理进度"),
            ("knowledge_search", "知识检索", "检索企业知识库"),
        ):
            s.execute(
                """INSERT INTO skill_registry(id, tenant_id, skill_code, skill_name, description, schema)
                   VALUES (%s, %s, %s, %s, %s, '{"input":{"type":"object"}}'::jsonb)""",
                (stable_uuid("skill", code), TENANT_ID, code, name, desc),
            )
        for code, name, kind, endpoint in (
            ("web_search", "联网搜索", "TOOL", "https://tool.example.com/search"),
            ("order_api", "订单系统 API", "TOOL", "https://erp.example.com/api/orders"),
            ("crm_mcp", "CRM MCP Server", "MCP", "https://mcp.example.com/crm"),
        ):
            s.execute(
                """INSERT INTO plugin_registry(id, tenant_id, plugin_code, plugin_name, plugin_type, endpoint)
                   VALUES (%s, %s, %s, %s, %s, %s)""",
                (stable_uuid("plugin", code), TENANT_ID, code, name, kind, endpoint),
            )
        for code, name, desc, count in (
            ("product_manual", "产品手册", "新能源产品手册与参数", 42),
            ("after_sales_faq", "售后 FAQ", "售后常见问题与话术", 128),
        ):
            s.execute(
                """INSERT INTO knowledge_base(id, tenant_id, kb_code, kb_name, description, document_count)
                   VALUES (%s, %s, %s, %s, %s, %s)""",
                (stable_uuid("kb", code), TENANT_ID, code, name, desc, count),
            )

        agents = [
            {
                "code": "customer_service", "name": "智能客服 Agent", "engine": "DSH",
                "description": "面向终端客户的 7x24 智能客服，支持订单查询与售后咨询",
                "status": "PUBLISHED", "published_version": "1.0.0", "draft_version": "1.1.0",
                "model": {"provider": "deepseek", "model": "deepseek-chat"},
                "skills": ["order_query", "knowledge_search"], "tools": ["order_api", "web_search"],
                "kbs": ["product_manual", "after_sales_faq"],
            },
            {
                "code": "ticket_assistant", "name": "售后工单助手", "engine": "LANGGRAPH",
                "description": "基于 LangGraph 的工单分派与处理助手，串联检索、决策与回复节点",
                "status": "PUBLISHED", "published_version": "1.0.0", "draft_version": None,
                "model": {"provider": "dashscope", "model": "qwen-max"},
                "skills": ["ticket_lookup"], "tools": ["crm_mcp"], "kbs": ["after_sales_faq"],
            },
            {
                "code": "knowledge_assistant", "name": "知识问答助手", "engine": "DSH",
                "description": "企业内部知识问答助手（草稿态）",
                "status": "DRAFT", "published_version": None, "draft_version": "0.9.0",
                "model": {"provider": "deepseek", "model": "deepseek-chat"},
                "skills": ["knowledge_search"], "tools": [], "kbs": ["product_manual"],
            },
        ]
        for agent in agents:
            agent_id = _agent_id(agent["code"])
            current_version_id = None
            if agent["published_version"]:
                current_version_id = _version_id(agent["code"], agent["published_version"])
            s.execute(
                """INSERT INTO agent_definition
                       (id, tenant_id, agent_code, agent_name, description, status, current_version_id,
                        created_by)
                   VALUES (%s, %s, %s, %s, %s, %s, %s, %s)""",
                (agent_id, TENANT_ID, agent["code"], agent["name"], agent["description"],
                 agent["status"], current_version_id, stable_uuid("user", "pm")),
            )
            for version, publish_status in (
                (agent["published_version"], "PUBLISHED"),
                (agent["draft_version"], "DRAFT"),
            ):
                if not version:
                    continue
                agent_config = {
                    "model": agent["model"],
                    "prompt": {"system": f"你是{agent['name']}，请专业、准确地回答用户问题。"},
                    "skills": agent["skills"],
                    "tools": agent["tools"],
                    "knowledge_bases": agent["kbs"],
                    "execution": {"timeout": 120, "max_retries": 2},
                }
                engine_config = {
                    "engine": agent["engine"],
                    "version": "1.0" if agent["engine"] == "DSH" else "0.2",
                    "graph": "ticket_flow" if agent["engine"] == "LANGGRAPH" else None,
                }
                s.execute(
                    """INSERT INTO agent_version
                           (id, tenant_id, agent_id, version, engine_type, engine_version,
                            agent_config, engine_config, publish_status, created_by)
                       VALUES (%s, %s, %s, %s, %s, %s, %s::jsonb, %s::jsonb, %s, %s)""",
                    (_version_id(agent["code"], version), TENANT_ID, agent_id, version,
                     agent["engine"], engine_config["version"],
                     _json(agent_config), _json(engine_config), publish_status,
                     stable_uuid("user", "dev")),
                )


def _json(value):
    import json
    return json.dumps(value, ensure_ascii=False, default=str)


app = create_app("agent-registry", db, seed=seed, outbox=True)


def _normalize_engine(value: str) -> str:
    engine = ENGINE_ALIASES.get(str(value or "").upper())
    if not engine:
        raise ApiError.bad(f"不支持的引擎类型：{value}，仅支持 DSH / LANGGRAPH")
    return engine


def _latest_version(s, agent_id: str):
    return s.fetch_one(
        "SELECT * FROM agent_version WHERE agent_id=%s ORDER BY created_at DESC LIMIT 1", (agent_id,)
    )


def agent_json(row: dict, version=None) -> dict:
    data = {
        "id": str(row["id"]),
        "tenant_id": str(row["tenant_id"]),
        "agent_code": row["agent_code"],
        "agent_name": row["agent_name"],
        "description": row["description"],
        "status": row["status"],
        "current_version_id": str(row["current_version_id"]) if row["current_version_id"] else None,
        "created_by": str(row["created_by"]) if row["created_by"] else None,
        "created_at": row["created_at"].isoformat() if row["created_at"] else None,
        "updated_at": row["updated_at"].isoformat() if row["updated_at"] else None,
    }
    if version:
        data["engine_type"] = version["engine_type"]
        data["engine_version"] = version["engine_version"]
        data["current_version"] = version["version"]
        data["publish_status"] = version["publish_status"]
    return data


def version_json(row: dict) -> dict:
    return {
        "id": str(row["id"]),
        "agent_id": str(row["agent_id"]),
        "version": row["version"],
        "engine_type": row["engine_type"],
        "engine_version": row["engine_version"],
        "agent_config": row["agent_config"],
        "engine_config": row["engine_config"],
        "engine_config_schema_version": row["engine_config_schema_version"],
        "platform_config_schema_version": row["platform_config_schema_version"],
        "publish_status": row["publish_status"],
        "created_by": str(row["created_by"]) if row["created_by"] else None,
        "created_at": row["created_at"].isoformat() if row["created_at"] else None,
    }


def definition_json(agent: dict, version: dict) -> dict:
    config = version.get("agent_config") or {}
    engine_config = version.get("engine_config") or {}
    return {
        "agent_id": str(agent["id"]),
        "tenant_id": str(agent["tenant_id"]),
        "name": agent["agent_name"],
        "description": agent["description"],
        "engine": {"type": version["engine_type"], "version": version["engine_version"] or ""},
        "agent_version": version["version"],
        "model_config": config.get("model") or {},
        "prompt": config.get("prompt") or {},
        "skills": config.get("skills") or [],
        "tools": config.get("tools") or [],
        "knowledge_bases": config.get("knowledge_bases") or [],
        "execution_config": config.get("execution") or {"timeout": 120, "max_retries": 2},
        "engine_config": engine_config,
    }


def _agent_row(s, agent_id: str):
    row = s.fetch_one("SELECT * FROM agent_definition WHERE id=%s AND deleted_at IS NULL", (agent_id,))
    if not row:
        raise ApiError.not_found("Agent 不存在")
    return row


@app.get("/api/v1/agent-registry/agents")
def list_agents(request: Request, page: int = 1, page_size: int = 20, keyword: str = "",
                status: str = "", engine: str = "", ctx: dict = Depends(current_auth)):
    page, page_size, offset = paging(page, page_size)
    clause = "tenant_id=%s AND deleted_at IS NULL"
    args = [ctx["tenant_id"]]
    if keyword:
        clause += " AND (agent_name ILIKE %s OR agent_code ILIKE %s)"
        args += [f"%{keyword}%"] * 2
    if status:
        clause += " AND status=%s"
        args.append(status.upper())
    if engine:
        clause += """ AND id IN (SELECT agent_id FROM agent_version WHERE engine_type=%s)"""
        args.append(_normalize_engine(engine))
    with db.session(tenant_id=ctx["tenant_id"]) as s:
        total = s.scalar(f"SELECT COUNT(1) FROM agent_definition WHERE {clause}", tuple(args))
        rows = s.fetch_all(
            f"SELECT * FROM agent_definition WHERE {clause} ORDER BY updated_at DESC LIMIT %s OFFSET %s",
            tuple(args + [page_size, offset]),
        )
        items = []
        for row in rows:
            version = None
            if row["current_version_id"]:
                version = s.fetch_one("SELECT * FROM agent_version WHERE id=%s", (row["current_version_id"],))
            items.append(agent_json(row, version))
    return page_result(request, items, total, page, page_size)


@app.post("/api/v1/agent-registry/agents")
def create_agent(request: Request, payload: dict = Body(default=None),
                 ctx: dict = Depends(require("agent:write"))):
    payload = payload or {}
    code = str(payload.get("agent_code") or "").strip()
    name = str(payload.get("agent_name") or "").strip()
    if not code or not name:
        raise ApiError.bad("agent_code 与 agent_name 必填")
    engine = _normalize_engine(payload.get("engine_type") or "DSH")
    agent_id = new_id()
    version_id = new_id()
    agent_config = {
        "model": payload.get("model_config") or {"provider": "deepseek", "model": "deepseek-chat"},
        "prompt": payload.get("prompt") or {"system": f"你是{name}。"},
        "skills": payload.get("skills") or [],
        "tools": payload.get("tools") or [],
        "knowledge_bases": payload.get("knowledge_bases") or [],
        "execution": payload.get("execution_config") or {"timeout": 120, "max_retries": 2},
    }
    engine_config = {"engine": engine, "version": payload.get("engine_version") or "1.0"}
    with db.session(tenant_id=ctx["tenant_id"]) as s:
        if s.fetch_one("SELECT 1 FROM agent_definition WHERE tenant_id=%s AND agent_code=%s",
                       (ctx["tenant_id"], code)):
            raise ApiError.conflict("Agent 编码已存在")
        s.execute(
            """INSERT INTO agent_definition
                   (id, tenant_id, agent_code, agent_name, description, status, created_by)
               VALUES (%s, %s, %s, %s, %s, 'DRAFT', %s)""",
            (agent_id, ctx["tenant_id"], code, name, payload.get("description"), ctx["user_id"]),
        )
        s.execute(
            """INSERT INTO agent_version
                   (id, tenant_id, agent_id, version, engine_type, engine_version,
                    agent_config, engine_config, publish_status, created_by)
               VALUES (%s, %s, %s, '1.0.0', %s, %s, %s::jsonb, %s::jsonb, 'DRAFT', %s)""",
            (version_id, ctx["tenant_id"], agent_id, engine, engine_config["version"],
             _json(agent_config), _json(engine_config), ctx["user_id"]),
        )
        record_audit(s, ctx, "agent.create", "agent_definition", agent_id,
                     after={"agent_code": code, "agent_name": name, "engine": engine})
        enqueue(s, "agent", agent_id, ctx["tenant_id"], "agent.created",
                {"agent_id": agent_id, "agent_code": code, "engine": engine})
    return ok(request, {"id": agent_id, "agent_code": code, "agent_name": name,
                        "current_version_id": version_id, "version": "1.0.0", "engine_type": engine})


@app.get("/api/v1/agent-registry/agents/{agent_id}")
def get_agent(agent_id: str, request: Request, ctx: dict = Depends(current_auth)):
    with db.session(tenant_id=ctx["tenant_id"]) as s:
        row = _agent_row(s, agent_id)
        version = None
        if row["current_version_id"]:
            version = s.fetch_one("SELECT * FROM agent_version WHERE id=%s", (row["current_version_id"],))
        versions = s.fetch_all(
            "SELECT * FROM agent_version WHERE agent_id=%s ORDER BY created_at DESC", (agent_id,)
        )
    return ok(request, {**agent_json(row, version), "versions": [version_json(v) for v in versions]})


@app.put("/api/v1/agent-registry/agents/{agent_id}")
def update_agent(agent_id: str, request: Request, payload: dict = Body(default=None),
                 ctx: dict = Depends(require("agent:write"))):
    payload = payload or {}
    with db.session(tenant_id=ctx["tenant_id"]) as s:
        row = _agent_row(s, agent_id)
        s.execute(
            "UPDATE agent_definition SET agent_name=%s, description=%s, updated_at=NOW() WHERE id=%s",
            (payload.get("agent_name") or row["agent_name"],
             payload.get("description", row["description"]), agent_id),
        )
        record_audit(s, ctx, "agent.update", "agent_definition", agent_id,
                     before={"agent_name": row["agent_name"]}, after=payload)
    return ok(request, {"updated": True})


@app.delete("/api/v1/agent-registry/agents/{agent_id}")
def delete_agent(agent_id: str, request: Request, ctx: dict = Depends(require("agent:write"))):
    with db.session(tenant_id=ctx["tenant_id"]) as s:
        _agent_row(s, agent_id)
        s.execute("UPDATE agent_definition SET deleted_at=NOW(), status='OFFLINE' WHERE id=%s", (agent_id,))
        record_audit(s, ctx, "agent.delete", "agent_definition", agent_id)
    return ok(request, {"deleted": True})


@app.get("/api/v1/agent-registry/agents/{agent_id}/versions")
def list_versions(agent_id: str, request: Request, ctx: dict = Depends(current_auth)):
    with db.session(tenant_id=ctx["tenant_id"]) as s:
        _agent_row(s, agent_id)
        rows = s.fetch_all(
            "SELECT * FROM agent_version WHERE agent_id=%s ORDER BY created_at DESC", (agent_id,)
        )
    return ok(request, [version_json(r) for r in rows])


@app.post("/api/v1/agent-registry/agents/{agent_id}/versions")
def create_version(agent_id: str, request: Request, payload: dict = Body(default=None),
                   ctx: dict = Depends(require("agent:write"))):
    payload = payload or {}
    with db.session(tenant_id=ctx["tenant_id"]) as s:
        agent = _agent_row(s, agent_id)
        latest = _latest_version(s, agent_id)
        version = payload.get("version") or version_bump(latest["version"] if latest else "1.0.0")
        if s.fetch_one("SELECT 1 FROM agent_version WHERE agent_id=%s AND version=%s", (agent_id, version)):
            raise ApiError.conflict("版本号已存在")
        engine = _normalize_engine(payload.get("engine_type") or (latest or {}).get("engine_type") or "DSH")
        agent_config = (latest or {}).get("agent_config") or {}
        if payload.get("agent_config"):
            agent_config = payload["agent_config"]
        engine_config = payload.get("engine_config") or (latest or {}).get("engine_config") or {}
        version_id = new_id()
        s.execute(
            """INSERT INTO agent_version
                   (id, tenant_id, agent_id, version, engine_type, engine_version,
                    agent_config, engine_config, publish_status, created_by)
               VALUES (%s, %s, %s, %s, %s, %s, %s::jsonb, %s::jsonb, 'DRAFT', %s)""",
            (version_id, ctx["tenant_id"], agent_id, version, engine,
             payload.get("engine_version") or (latest or {}).get("engine_version") or "1.0",
             _json(agent_config), _json(engine_config), ctx["user_id"]),
        )
        s.execute("UPDATE agent_definition SET updated_at=NOW() WHERE id=%s", (agent_id,))
        record_audit(s, ctx, "agent.version.create", "agent_version", version_id,
                     after={"agent_id": agent_id, "version": version, "engine": engine})
    return ok(request, {"id": version_id, "version": version, "engine_type": engine,
                        "agent_id": agent_id, "agent_code": agent["agent_code"]})


@app.get("/api/v1/agent-registry/agents/{agent_id}/versions/{version_id}")
def get_version(agent_id: str, version_id: str, request: Request,
                ctx: dict = Depends(current_auth)):
    with db.session(tenant_id=ctx["tenant_id"]) as s:
        row = s.fetch_one("SELECT * FROM agent_version WHERE id=%s AND agent_id=%s", (version_id, agent_id))
    if not row:
        raise ApiError.not_found("版本不存在")
    return ok(request, version_json(row))


@app.put("/api/v1/agent-registry/agents/{agent_id}/versions/{version_id}")
def update_version(agent_id: str, version_id: str, request: Request,
                   payload: dict = Body(default=None), ctx: dict = Depends(require("agent:write"))):
    payload = payload or {}
    with db.session(tenant_id=ctx["tenant_id"]) as s:
        row = s.fetch_one("SELECT * FROM agent_version WHERE id=%s AND agent_id=%s", (version_id, agent_id))
        if not row:
            raise ApiError.not_found("版本不存在")
        if row["publish_status"] != "DRAFT":
            raise ApiError.conflict("已发布版本不可原地修改，请创建新版本")
        engine = _normalize_engine(payload.get("engine_type") or row["engine_type"])
        agent_config = payload.get("agent_config", row["agent_config"])
        engine_config = payload.get("engine_config", row["engine_config"])
        schema_version = version_bump(row["engine_config_schema_version"]) if "engine_config" in payload else row["engine_config_schema_version"]
        s.execute(
            """UPDATE agent_version
               SET engine_type=%s, engine_version=%s, agent_config=%s::jsonb, engine_config=%s::jsonb,
                   engine_config_schema_version=%s
               WHERE id=%s""",
            (engine, payload.get("engine_version", row["engine_version"]),
             _json(agent_config), _json(engine_config), schema_version, version_id),
        )
        record_audit(s, ctx, "agent.version.update", "agent_version", version_id,
                     before=version_json(row), after=payload)
    return ok(request, {"updated": True})


@app.post("/api/v1/agent-registry/agents/{agent_id}/validate")
def validate_agent(agent_id: str, request: Request, payload: dict = Body(default=None),
                   ctx: dict = Depends(require("agent:test"))):
    payload = payload or {}
    checks = []
    with db.session(tenant_id=ctx["tenant_id"]) as s:
        _agent_row(s, agent_id)
        version = _latest_version(s, agent_id)
        if payload.get("version_id"):
            version = s.fetch_one("SELECT * FROM agent_version WHERE id=%s", (payload["version_id"],))
        if not version:
            raise ApiError.not_found("Agent 版本不存在")
        config = version["agent_config"] or {}
        engine_ok = version["engine_type"] in ENGINES
        checks.append({"name": "引擎类型", "status": "PASS" if engine_ok else "FAIL",
                       "message": f"引擎 {version['engine_type']}" if engine_ok else "引擎类型不支持"})
        model = config.get("model") or {}
        model_row = None
        if model.get("provider") and model.get("model"):
            model_row = s.fetch_one(
                "SELECT * FROM model_registry WHERE tenant_id=%s AND provider=%s AND model_name=%s",
                (ctx["tenant_id"], model["provider"], model["model"]),
            )
        checks.append({"name": "模型配置", "status": "PASS" if model_row else "FAIL",
                       "message": f"{model.get('provider')}/{model.get('model')}" if model_row else "模型未注册"})
        timeout = (config.get("execution") or {}).get("timeout", 120)
        timeout_ok = isinstance(timeout, int) and 1 <= timeout <= 3600
        checks.append({"name": "执行超时", "status": "PASS" if timeout_ok else "FAIL",
                       "message": f"{timeout}s"})
        for key, table, column in (("skills", "skill_registry", "skill_code"),
                                   ("tools", "plugin_registry", "plugin_code"),
                                   ("knowledge_bases", "knowledge_base", "kb_code")):
            refs = config.get(key) or []
            missing = []
            for ref in refs:
                found = s.fetch_one(
                    f"SELECT 1 FROM {table} WHERE tenant_id=%s AND {column}=%s", (ctx["tenant_id"], ref)
                )
                if not found:
                    missing.append(ref)
            checks.append({
                "name": key, "status": "FAIL" if missing else "PASS",
                "message": ("缺失引用：" + ", ".join(missing)) if missing else f"{len(refs)} 项引用有效",
            })
    valid = all(c["status"] == "PASS" for c in checks)
    return ok(request, {"valid": valid, "checks": checks, "version": version["version"],
                        "engine_type": version["engine_type"]})


@app.get("/api/v1/agent-registry/agents/{agent_id}/definition")
def get_definition(agent_id: str, request: Request, ctx: dict = Depends(current_auth)):
    with db.session(tenant_id=ctx["tenant_id"]) as s:
        agent = _agent_row(s, agent_id)
        version = None
        if agent["current_version_id"]:
            version = s.fetch_one("SELECT * FROM agent_version WHERE id=%s", (agent["current_version_id"],))
        if not version:
            version = _latest_version(s, agent_id)
    if not version:
        raise ApiError.not_found("Agent 尚无版本")
    return ok(request, definition_json(agent, version))


@app.put("/api/v1/agent-registry/agents/{agent_id}/definition")
def put_definition(agent_id: str, request: Request, payload: dict = Body(default=None),
                   ctx: dict = Depends(require("agent:write"))):
    payload = payload or {}
    with db.session(tenant_id=ctx["tenant_id"]) as s:
        agent = _agent_row(s, agent_id)
        version = None
        if payload.get("version_id"):
            version = s.fetch_one("SELECT * FROM agent_version WHERE id=%s", (payload["version_id"],))
        elif agent["current_version_id"]:
            version = s.fetch_one("SELECT * FROM agent_version WHERE id=%s", (agent["current_version_id"],))
        if not version:
            version = _latest_version(s, agent_id)
        if not version:
            raise ApiError.not_found("Agent 尚无版本")
        if version["publish_status"] != "DRAFT":
            raise ApiError.conflict("已发布版本不可修改，请先创建新版本")
        config = {
            "model": payload.get("model_config", (version["agent_config"] or {}).get("model")),
            "prompt": payload.get("prompt", (version["agent_config"] or {}).get("prompt")),
            "skills": payload.get("skills", (version["agent_config"] or {}).get("skills")),
            "tools": payload.get("tools", (version["agent_config"] or {}).get("tools")),
            "knowledge_bases": payload.get("knowledge_bases",
                                           (version["agent_config"] or {}).get("knowledge_bases")),
            "execution": payload.get("execution_config",
                                     (version["agent_config"] or {}).get("execution")),
        }
        engine = _normalize_engine((payload.get("engine") or {}).get("type") or version["engine_type"])
        s.execute(
            """UPDATE agent_version SET agent_config=%s::jsonb, engine_type=%s,
                   engine_config_schema_version=%s WHERE id=%s""",
            (_json(config), engine, version_bump(version["engine_config_schema_version"]), version["id"]),
        )
        record_audit(s, ctx, "agent.definition.update", "agent_version", version["id"],
                     after={"engine": engine})
    return ok(request, {"updated": True, "version_id": version["id"]})


# ------------------------------ 目录能力 ------------------------------
@app.get("/api/v1/agent-registry/models")
def list_models(request: Request, ctx: dict = Depends(current_auth)):
    with db.session(tenant_id=ctx["tenant_id"]) as s:
        rows = s.fetch_all("SELECT * FROM model_registry WHERE tenant_id=%s ORDER BY provider, model_name",
                           (ctx["tenant_id"],))
    return ok(request, [{
        "id": str(r["id"]), "provider": r["provider"], "model_name": r["model_name"],
        "api_base": r["api_base"], "status": r["status"], "config": r["config"],
    } for r in rows])


@app.post("/api/v1/agent-registry/models")
def create_model(request: Request, payload: dict = Body(default=None),
                 ctx: dict = Depends(require("catalog:write"))):
    payload = payload or {}
    provider = str(payload.get("provider") or "").strip()
    model_name = str(payload.get("model_name") or "").strip()
    if not provider or not model_name:
        raise ApiError.bad("provider 与 model_name 必填")
    model_id = new_id()
    with db.session(tenant_id=ctx["tenant_id"]) as s:
        if s.fetch_one("SELECT 1 FROM model_registry WHERE tenant_id=%s AND provider=%s AND model_name=%s",
                       (ctx["tenant_id"], provider, model_name)):
            raise ApiError.conflict("模型已注册")
        s.execute(
            """INSERT INTO model_registry(id, tenant_id, provider, model_name, api_base, config)
               VALUES (%s, %s, %s, %s, %s, %s::jsonb)""",
            (model_id, ctx["tenant_id"], provider, model_name, payload.get("api_base"),
             _json(payload.get("config") or {})),
        )
        record_audit(s, ctx, "model.create", "model_registry", model_id,
                     after={"provider": provider, "model": model_name})
    return ok(request, {"id": model_id, "provider": provider, "model_name": model_name})


@app.get("/api/v1/agent-registry/skills")
def list_skills(request: Request, ctx: dict = Depends(current_auth)):
    with db.session(tenant_id=ctx["tenant_id"]) as s:
        rows = s.fetch_all("SELECT * FROM skill_registry WHERE tenant_id=%s ORDER BY skill_code",
                           (ctx["tenant_id"],))
    return ok(request, [{
        "id": str(r["id"]), "skill_code": r["skill_code"], "skill_name": r["skill_name"],
        "description": r["description"], "version": r["version"], "status": r["status"],
        "schema": r["schema"],
    } for r in rows])


@app.post("/api/v1/agent-registry/skills")
def create_skill(request: Request, payload: dict = Body(default=None),
                 ctx: dict = Depends(require("catalog:write"))):
    payload = payload or {}
    code = str(payload.get("skill_code") or "").strip()
    name = str(payload.get("skill_name") or "").strip()
    if not code or not name:
        raise ApiError.bad("skill_code 与 skill_name 必填")
    skill_id = new_id()
    with db.session(tenant_id=ctx["tenant_id"]) as s:
        if s.fetch_one("SELECT 1 FROM skill_registry WHERE tenant_id=%s AND skill_code=%s",
                       (ctx["tenant_id"], code)):
            raise ApiError.conflict("Skill 已存在")
        s.execute(
            """INSERT INTO skill_registry(id, tenant_id, skill_code, skill_name, description, schema)
               VALUES (%s, %s, %s, %s, %s, %s::jsonb)""",
            (skill_id, ctx["tenant_id"], code, name, payload.get("description"),
             _json(payload.get("schema") or {})),
        )
        record_audit(s, ctx, "skill.create", "skill_registry", skill_id, after={"skill_code": code})
    return ok(request, {"id": skill_id, "skill_code": code, "skill_name": name})


@app.post("/api/v1/agent-registry/skills/{skill_id}/versions")
def bump_skill(skill_id: str, request: Request, ctx: dict = Depends(require("catalog:write"))):
    with db.session(tenant_id=ctx["tenant_id"]) as s:
        row = s.fetch_one("SELECT * FROM skill_registry WHERE id=%s", (skill_id,))
        if not row:
            raise ApiError.not_found("Skill 不存在")
        new_version = version_bump(row["version"])
        s.execute("UPDATE skill_registry SET version=%s WHERE id=%s", (new_version, skill_id))
        record_audit(s, ctx, "skill.version.create", "skill_registry", skill_id,
                     after={"version": new_version})
    return ok(request, {"id": skill_id, "version": new_version})


@app.get("/api/v1/agent-registry/plugins")
def list_plugins(request: Request, ctx: dict = Depends(current_auth)):
    with db.session(tenant_id=ctx["tenant_id"]) as s:
        rows = s.fetch_all("SELECT * FROM plugin_registry WHERE tenant_id=%s ORDER BY plugin_code",
                           (ctx["tenant_id"],))
    return ok(request, [{
        "id": str(r["id"]), "plugin_code": r["plugin_code"], "plugin_name": r["plugin_name"],
        "plugin_type": r["plugin_type"], "endpoint": r["endpoint"], "status": r["status"],
        "config": r["config"],
    } for r in rows])


@app.post("/api/v1/agent-registry/plugins")
def create_plugin(request: Request, payload: dict = Body(default=None),
                  ctx: dict = Depends(require("catalog:write"))):
    payload = payload or {}
    code = str(payload.get("plugin_code") or "").strip()
    name = str(payload.get("plugin_name") or "").strip()
    if not code or not name:
        raise ApiError.bad("plugin_code 与 plugin_name 必填")
    kind = str(payload.get("plugin_type") or "TOOL").upper()
    if kind not in ("TOOL", "MCP"):
        raise ApiError.bad("plugin_type 仅支持 TOOL / MCP")
    plugin_id = new_id()
    with db.session(tenant_id=ctx["tenant_id"]) as s:
        if s.fetch_one("SELECT 1 FROM plugin_registry WHERE tenant_id=%s AND plugin_code=%s",
                       (ctx["tenant_id"], code)):
            raise ApiError.conflict("插件已存在")
        s.execute(
            """INSERT INTO plugin_registry(id, tenant_id, plugin_code, plugin_name, plugin_type,
                   endpoint, config)
               VALUES (%s, %s, %s, %s, %s, %s, %s::jsonb)""",
            (plugin_id, ctx["tenant_id"], code, name, kind, payload.get("endpoint"),
             _json(payload.get("config") or {})),
        )
        record_audit(s, ctx, "plugin.create", "plugin_registry", plugin_id, after={"plugin_code": code})
    return ok(request, {"id": plugin_id, "plugin_code": code, "plugin_type": kind})


@app.get("/api/v1/agent-registry/knowledge-bases")
def list_knowledge_bases(request: Request, ctx: dict = Depends(current_auth)):
    with db.session(tenant_id=ctx["tenant_id"]) as s:
        rows = s.fetch_all("SELECT * FROM knowledge_base WHERE tenant_id=%s ORDER BY kb_code",
                           (ctx["tenant_id"],))
    return ok(request, [{
        "id": str(r["id"]), "kb_code": r["kb_code"], "kb_name": r["kb_name"],
        "description": r["description"], "document_count": r["document_count"], "status": r["status"],
    } for r in rows])


@app.post("/api/v1/agent-registry/knowledge-bases")
def create_knowledge_base(request: Request, payload: dict = Body(default=None),
                          ctx: dict = Depends(require("catalog:write"))):
    payload = payload or {}
    code = str(payload.get("kb_code") or "").strip()
    name = str(payload.get("kb_name") or "").strip()
    if not code or not name:
        raise ApiError.bad("kb_code 与 kb_name 必填")
    kb_id = new_id()
    with db.session(tenant_id=ctx["tenant_id"]) as s:
        if s.fetch_one("SELECT 1 FROM knowledge_base WHERE tenant_id=%s AND kb_code=%s",
                       (ctx["tenant_id"], code)):
            raise ApiError.conflict("知识库已存在")
        s.execute(
            """INSERT INTO knowledge_base(id, tenant_id, kb_code, kb_name, description)
               VALUES (%s, %s, %s, %s, %s)""",
            (kb_id, ctx["tenant_id"], code, name, payload.get("description")),
        )
        record_audit(s, ctx, "kb.create", "knowledge_base", kb_id, after={"kb_code": code})
    return ok(request, {"id": kb_id, "kb_code": code, "kb_name": name})


@app.get("/api/v1/agent-registry/catalog")
def catalog_summary(request: Request, ctx: dict = Depends(current_auth)):
    with db.session(tenant_id=ctx["tenant_id"]) as s:
        agent_count = s.scalar("SELECT COUNT(1) FROM agent_definition WHERE tenant_id=%s AND deleted_at IS NULL",
                               (ctx["tenant_id"],))
        return ok(request, {
            "agents": agent_count,
            "models": s.scalar("SELECT COUNT(1) FROM model_registry WHERE tenant_id=%s", (ctx["tenant_id"],)),
            "skills": s.scalar("SELECT COUNT(1) FROM skill_registry WHERE tenant_id=%s", (ctx["tenant_id"],)),
            "plugins": s.scalar("SELECT COUNT(1) FROM plugin_registry WHERE tenant_id=%s", (ctx["tenant_id"],)),
            "knowledge_bases": s.scalar("SELECT COUNT(1) FROM knowledge_base WHERE tenant_id=%s",
                                        (ctx["tenant_id"],)),
        })


# ------------------------------ 内部接口 ------------------------------
@app.get("/internal/agents/{agent_id}")
def internal_agent(agent_id: str, request: Request,
                   x_tenant_id: str = Header(default=""),
                   _: bool = Depends(require_internal)):
    with db.session(system=True) as s:
        agent = s.fetch_one("SELECT * FROM agent_definition WHERE id=%s", (agent_id,))
        if not agent:
            raise ApiError.not_found("Agent 不存在")
        if x_tenant_id and str(agent["tenant_id"]) != x_tenant_id:
            raise ApiError.tenant_violation("Agent 不属于当前租户")
        version = None
        if agent["current_version_id"]:
            version = s.fetch_one("SELECT * FROM agent_version WHERE id=%s", (agent["current_version_id"],))
    return ok(request, {**agent_json(agent, version),
                        "definition": definition_json(agent, version) if version else None})


@app.get("/internal/agents/{agent_id}/versions/{version_id}")
def internal_version(agent_id: str, version_id: str, request: Request,
                     x_tenant_id: str = Header(default=""),
                     _: bool = Depends(require_internal)):
    with db.session(system=True) as s:
        version = s.fetch_one("SELECT * FROM agent_version WHERE id=%s AND agent_id=%s",
                              (version_id, agent_id))
        if not version:
            raise ApiError.not_found("版本不存在")
        if x_tenant_id and str(version["tenant_id"]) != x_tenant_id:
            raise ApiError.tenant_violation("版本不属于当前租户")
        agent = s.fetch_one("SELECT * FROM agent_definition WHERE id=%s", (agent_id,))
    return ok(request, {**version_json(version),
                        "definition": definition_json(agent, version) if agent else None})


@app.post("/internal/agents/{agent_id}/publish")
def internal_publish(agent_id: str, request: Request, payload: dict = Body(default=None),
                     x_tenant_id: str = Header(default=""), _: bool = Depends(require_internal)):
    payload = payload or {}
    version_id = payload.get("version_id")
    with db.session(system=True) as s:
        agent = s.fetch_one("SELECT * FROM agent_definition WHERE id=%s", (agent_id,))
        if not agent:
            raise ApiError.not_found("Agent 不存在")
        version = s.fetch_one("SELECT * FROM agent_version WHERE id=%s AND agent_id=%s",
                              (version_id, agent_id)) if version_id else None
        if not version:
            raise ApiError.not_found("版本不存在")
        s.execute("UPDATE agent_version SET publish_status='PUBLISHED' WHERE id=%s", (version["id"],))
        s.execute(
            """UPDATE agent_definition SET status='PUBLISHED', current_version_id=%s, updated_at=NOW()
               WHERE id=%s""",
            (version["id"], agent_id),
        )
        record_audit(s, {"tenant_id": str(agent["tenant_id"]), "user_id": payload.get("operator_id"),
                         "username": "lifecycle"}, "agent.publish", "agent_definition", agent_id,
                     after={"version": version["version"]})
        enqueue(s, "agent", agent_id, str(agent["tenant_id"]), "agent.published",
                {"agent_id": agent_id, "version": version["version"],
                 "engine": version["engine_type"]})
    return ok(request, {"agent_id": agent_id, "version_id": version["id"],
                        "version": version["version"], "engine_type": version["engine_type"]})


@app.post("/internal/agents/{agent_id}/status")
def internal_status(agent_id: str, request: Request, payload: dict = Body(default=None),
                    _: bool = Depends(require_internal)):
    status = str((payload or {}).get("status") or "").upper()
    if status not in ("DRAFT", "PUBLISHED", "OFFLINE"):
        raise ApiError.bad("非法状态")
    with db.session(system=True) as s:
        cur = s.execute("UPDATE agent_definition SET status=%s, updated_at=NOW() WHERE id=%s",
                        (status, agent_id))
        if cur.rowcount == 0:
            raise ApiError.not_found("Agent 不存在")
        agent = s.fetch_one("SELECT * FROM agent_definition WHERE id=%s", (agent_id,))
        enqueue(s, "agent", agent_id, str(agent["tenant_id"]), "agent.status_changed",
                {"agent_id": agent_id, "status": status})
    return ok(request, {"agent_id": agent_id, "status": status})
