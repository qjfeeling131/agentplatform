"""全链路集成测试：公共微服务、Agent 生命周期、双引擎、灰度路由、RLS 隔离与运维监控。"""
import importlib
import time

import httpx
import pytest

from conftest import auth, internal_headers, login, wait_until


@pytest.fixture(scope="module")
def gw(stack):
    return stack["gateway"]


@pytest.fixture(scope="module")
def admin(gw):
    return login(gw, "admin")


@pytest.fixture(scope="module")
def pm(gw):
    return login(gw, "pm")


@pytest.fixture(scope="module")
def business(gw):
    return login(gw, "user")


def test_public_services_available(gw, admin):
    headers = auth(admin["access_token"])
    tenant = httpx.get(f"{gw}/api/v1/tenants/current", headers=headers).json()["data"]
    assert tenant["tenant_code"] == "xingchi"
    assert tenant["policy"]["rls_enabled"] is True
    assert len(tenant["quotas"]) >= 3

    me = httpx.get(f"{gw}/api/v1/users/me", headers=headers).json()["data"]
    assert me["username"] == "admin"

    users = httpx.get(f"{gw}/api/v1/users", headers=headers).json()["data"]
    assert users["total"] >= 7

    templates = httpx.get(f"{gw}/api/v1/notifications/templates", headers=headers).json()["data"]
    assert any(t["template_code"] == "agent.published" for t in templates)

    models = httpx.get(f"{gw}/api/v1/agent-registry/models", headers=headers).json()["data"]
    assert any(m["model_name"] == "deepseek-chat" for m in models)

    catalog = httpx.get(f"{gw}/api/v1/agent-registry/catalog", headers=headers).json()["data"]
    assert catalog["agents"] >= 3
    assert catalog["skills"] >= 3
    assert catalog["knowledge_bases"] >= 2


def test_token_refresh_rotation(gw):
    session = login(gw, "admin")
    resp = httpx.post(f"{gw}/api/v1/iam/token/refresh",
                      json={"refresh_token": session["refresh_token"]})
    data = resp.json()["data"]
    assert data["access_token"]
    assert data["refresh_token"] != session["refresh_token"]
    me = httpx.get(f"{gw}/api/v1/iam/me", headers=auth(data["access_token"]))
    assert me.status_code == 200


def test_tenant_isolation_and_rls(gw, admin):
    headers = auth(admin["access_token"])
    created = httpx.post(f"{gw}/api/v1/tenants", headers=headers, json={
        "tenant_code": "isolation_test", "tenant_name": "隔离测试租户",
    }).json()["data"]
    tenant_b = created["id"]

    user = httpx.post(f"{gw}/api/v1/users", headers=headers, json={
        "username": "isolation_user", "display_name": "隔离测试用户",
    }).json()["data"]

    iam_port = 15201
    resp = httpx.post(f"http://127.0.0.1:{iam_port}/internal/iam/credentials",
                      headers=internal_headers(),
                      json={"user_id": user["id"], "username": "isolation_user",
                            "password": "eap123456"})
    assert resp.status_code == 200

    member = httpx.post(f"{gw}/api/v1/tenants/{tenant_b}/members", headers=headers, json={
        "user_id": user["id"], "member_role": "business_user",
    })
    assert member.status_code == 200, member.text

    tenant_b_session = login(gw, "isolation_user", tenant_id=tenant_b)
    assert tenant_b_session["user"]["tenant_id"] == tenant_b
    tenant_b_headers = auth(tenant_b_session["access_token"])

    agents_b = httpx.get(f"{gw}/api/v1/agent-registry/agents", headers=tenant_b_headers).json()["data"]
    assert agents_b["total"] == 0

    agents_a = httpx.get(f"{gw}/api/v1/agent-registry/agents", headers=headers).json()["data"]
    seeded_agent_id = agents_a["items"][0]["id"]
    cross = httpx.get(f"{gw}/api/v1/agent-registry/agents/{seeded_agent_id}", headers=tenant_b_headers)
    assert cross.status_code == 404
    assert cross.json()["code"] == "RESOURCE_001"

    # 客户端伪造租户 Header 必须被拒绝
    forged = httpx.get(f"{gw}/api/v1/agent-registry/agents",
                       headers={**tenant_b_headers, "x-tenant-id": admin["user"]["tenant_id"]})
    assert forged.status_code in (401, 403) or forged.json()["data"]["total"] == 0

    # 数据库层 RLS 第二道防线：同一数据库不同租户上下文互相不可见
    registry = importlib.import_module("services.agent_registry.main")
    with registry.db.session(tenant_id=tenant_b) as session:
        assert session.scalar("SELECT COUNT(1) FROM agent_definition") == 0
    with registry.db.session(tenant_id=admin["user"]["tenant_id"]) as session:
        assert session.scalar("SELECT COUNT(1) FROM agent_definition") >= 3


def test_agent_lifecycle_and_dsh_execution(gw, admin):
    headers = auth(admin["access_token"])
    created = httpx.post(f"{gw}/api/v1/agent-registry/agents", headers=headers, json={
        "agent_code": "e2e_assistant", "agent_name": "E2E 测试助手",
        "description": "集成测试创建", "engine_type": "DSH",
        "model_config": {"provider": "deepseek", "model": "deepseek-chat"},
        "skills": ["knowledge_search"], "tools": ["web_search"],
        "knowledge_bases": ["product_manual"],
    }).json()["data"]
    agent_id = created["id"]
    version_id = created["current_version_id"]

    validation = httpx.post(f"{gw}/api/v1/agent-registry/agents/{agent_id}/validate",
                            headers=headers, json={"version_id": version_id}).json()["data"]
    assert validation["valid"] is True, validation

    assert httpx.post(f"{gw}/api/v1/agent-lifecycle/agents/{agent_id}/submit",
                      headers=headers).json()["data"]["status"] == "SUBMITTED"
    assert httpx.post(f"{gw}/api/v1/agent-lifecycle/agents/{agent_id}/approve",
                      headers=headers).json()["data"]["status"] == "APPROVED"
    published = httpx.post(f"{gw}/api/v1/agent-lifecycle/agents/{agent_id}/publish",
                           headers=headers, json={"version_id": version_id}).json()["data"]
    assert published["release_id"]

    timeline = httpx.get(f"{gw}/api/v1/agent-lifecycle/agents/{agent_id}/timeline",
                         headers=headers).json()["data"]
    assert any(item["action"] == "publish" for item in timeline)

    executions = httpx.get(f"{gw}/api/v1/agent-execution/executions",
                           headers=headers).json()["data"]
    before = executions["total"]

    created_exec = httpx.post(f"{gw}/api/v1/agent-execution/executions", headers=headers, json={
        "agent_id": agent_id, "input": {"message": "帮我查询订单 10086 的状态"},
    }).json()["data"]
    assert created_exec["routing"]["engine_type"] == "DSH"
    execution_id = created_exec["execution_id"]

    final = wait_until(lambda: (lambda r: r if r["status"] == "SUCCEEDED" else None)(
        httpx.get(f"{gw}/api/v1/agent-execution/executions/{execution_id}",
                  headers=headers).json()["data"]), timeout=30)
    assert final["result"]["engine"] == "DSH"

    result = httpx.get(f"{gw}/api/v1/agent-execution/executions/{execution_id}/result",
                       headers=headers).json()["data"]
    assert result["status"] == "SUCCEEDED"
    assert "E2E" not in result["result"]["answer"]

    detail = httpx.get(f"{gw}/api/v1/agent-execution/executions/{execution_id}",
                       headers=headers).json()["data"]
    assert any(event["event_type"] == "TOKEN_USAGE" for event in detail["events"])

    overview = wait_until(lambda: (lambda o: o if o["executions"] > before else None)(
        httpx.get(f"{gw}/api/v1/agentops/overview", headers=headers).json()["data"]), timeout=20)
    assert overview["total_tokens"] > 0
    assert overview["estimated_cost"] > 0

    ops_execution = wait_until(lambda: (lambda r: r if r["usage"] else None)(
        httpx.get(f"{gw}/api/v1/agentops/executions/{execution_id}", headers=headers).json()["data"]),
        timeout=20)
    assert ops_execution["status"] == "SUCCEEDED"
    assert ops_execution["usage"][0]["total_tokens"] > 0

    audit = wait_until(lambda: (lambda r: r if r["total"] > 0 else None)(
        httpx.get(f"{gw}/api/v1/audits/events", headers=headers,
                  params={"action": "agent.create"}).json()["data"]), timeout=20)
    assert audit["items"][0]["action"] == "agent.create"


def test_langgraph_engine_execution(gw, admin):
    headers = auth(admin["access_token"])
    agents = httpx.get(f"{gw}/api/v1/agent-registry/agents", headers=headers,
                       params={"keyword": "售后"}).json()["data"]
    assert agents["total"] >= 1
    agent = agents["items"][0]
    assert agent["engine_type"] == "LANGGRAPH"

    created = httpx.post(f"{gw}/api/v1/agent-execution/executions", headers=headers, json={
        "agent_id": agent["id"], "input": {"message": "处理工单 T-2026-001"},
    }).json()["data"]
    assert created["routing"]["engine_type"] == "LANGGRAPH"

    final = wait_until(lambda: (lambda r: r if r["status"] in ("SUCCEEDED", "FAILED") else None)(
        httpx.get(f"{gw}/api/v1/agent-execution/executions/{created['execution_id']}",
                  headers=headers).json()["data"]), timeout=30)
    assert final["status"] == "SUCCEEDED"
    assert final["result"]["engine"] == "LANGGRAPH"

    engines = httpx.get(f"{gw}/api/v1/agent-execution/engines", headers=headers).json()["data"]
    assert {e["engine"] for e in engines} == {"DSH", "LANGGRAPH"}
    assert all(e["available"] for e in engines)


def test_gray_release_routing(gw, admin, pm, business):
    admin_headers = auth(admin["access_token"])
    agents = httpx.get(f"{gw}/api/v1/agent-registry/agents", headers=admin_headers,
                       params={"keyword": "智能客服"}).json()["data"]
    agent_id = agents["items"][0]["id"]

    releases = httpx.get(f"{gw}/api/v1/release-manager/releases", headers=admin_headers,
                         params={"agent_id": agent_id}).json()["data"]
    assert releases["total"] >= 2
    rule_types = {rule["rule_type"] for item in releases["items"] for rule in item["rules"]}
    assert {"DEFAULT", "USER", "PERCENTAGE"} <= rule_types

    pm_execution = httpx.post(f"{gw}/api/v1/agent-execution/executions",
                              headers=auth(pm["access_token"]),
                              json={"agent_id": agent_id, "input": {"message": "灰度路由验证"}}).json()["data"]
    assert pm_execution["routing"]["matched_rule"] == "USER"
    assert pm_execution["routing"]["version"] == "1.1.0"

    business_execution = httpx.post(f"{gw}/api/v1/agent-execution/executions",
                                    headers=auth(business["access_token"]),
                                    json={"agent_id": agent_id, "input": {"message": "普通用户路由"}}).json()["data"]
    assert business_execution["routing"]["matched_rule"] in ("PERCENTAGE", "DEFAULT")

    # 回滚后规则不再命中灰度版本
    gray_release = next(item for item in releases["items"] if item["version"] == "1.1.0")
    rollback = httpx.post(f"{gw}/api/v1/release-manager/releases/{gray_release['id']}/rollback",
                          headers=admin_headers, json={"reason": "集成测试回滚"})
    assert rollback.json()["data"]["release_status"] == "ROLLED_BACK"
    after = httpx.post(f"{gw}/api/v1/agent-execution/executions",
                       headers=auth(pm["access_token"]),
                       json={"agent_id": agent_id, "input": {"message": "回滚后路由"}}).json()["data"]
    assert after["routing"]["version"] == "1.0.0"


def test_sse_streaming(gw, admin):
    headers = auth(admin["access_token"])
    agents = httpx.get(f"{gw}/api/v1/agent-registry/agents", headers=headers,
                       params={"keyword": "智能客服"}).json()["data"]
    agent_id = agents["items"][0]["id"]
    created = httpx.post(f"{gw}/api/v1/agent-execution/executions", headers=headers,
                         json={"agent_id": agent_id, "input": {"message": "SSE 验证"}}).json()["data"]
    execution_id = created["execution_id"]
    wait_until(lambda: httpx.get(f"{gw}/api/v1/agent-execution/executions/{execution_id}",
                                 headers=headers).json()["data"]["status"] in
               ("SUCCEEDED", "FAILED", "CANCELLED"), timeout=30)
    events = []
    with httpx.stream("GET", f"{gw}/api/v1/agent-execution/executions/{execution_id}/stream",
                      headers=headers, timeout=30) as response:
        assert response.status_code == 200
        for line in response.iter_lines():
            if line.startswith("event:"):
                events.append(line.split(":", 1)[1].strip())
            if "STREAM_CLOSED" in line:
                break
    assert "EXECUTION_STARTED" in events
    assert "TOKEN_USAGE" in events


def test_failure_execution_recorded(gw, admin):
    headers = auth(admin["access_token"])
    agents = httpx.get(f"{gw}/api/v1/agent-registry/agents", headers=headers,
                       params={"keyword": "智能客服"}).json()["data"]
    agent_id = agents["items"][0]["id"]
    created = httpx.post(f"{gw}/api/v1/agent-execution/executions", headers=headers,
                         json={"agent_id": agent_id, "input": {"message": "please fail"}}).json()["data"]
    final = wait_until(lambda: (lambda r: r if r["status"] in ("FAILED", "SUCCEEDED") else None)(
        httpx.get(f"{gw}/api/v1/agent-execution/executions/{created['execution_id']}",
                  headers=headers).json()["data"]), timeout=30)
    assert final["status"] == "FAILED"
    ops = wait_until(lambda: (lambda r: r if r["status"] == "FAILED" else None)(
        httpx.get(f"{gw}/api/v1/agentops/executions/{created['execution_id']}",
                  headers=headers).json()["data"]), timeout=20)
    assert ops["error_code"] == "ENGINE_FAILED"


def test_notifications_and_files(gw, admin):
    headers = auth(admin["access_token"])
    sent = httpx.post(f"{gw}/api/v1/notifications/send", headers=headers, json={
        "template_code": "agent.published", "variables": {"agent_name": "E2E 测试助手"},
        "recipient": "admin@xingchi.com",
    }).json()["data"]
    assert sent["status"] == "SENT"
    messages = httpx.get(f"{gw}/api/v1/notifications/messages", headers=headers).json()["data"]
    assert messages["total"] >= 1

    presign = httpx.post(f"{gw}/api/v1/files/presign", headers=headers, json={
        "file_name": "readme.txt", "content_type": "text/plain",
    }).json()["data"]
    upload = httpx.put(f"{gw}{presign['upload_url']}", content=b"hello eap file service")
    assert upload.json()["data"]["status"] == "ACTIVE"

    download = httpx.get(f"{gw}/api/v1/files/{presign['file_id']}/download",
                         headers=headers).json()["data"]
    content = httpx.get(f"{gw}{download['url']}")
    assert content.content == b"hello eap file service"


def test_permissions_and_audit(gw, business, admin):
    resp = httpx.post(f"{gw}/api/v1/agent-registry/agents",
                      headers=auth(business["access_token"]),
                      json={"agent_code": "forbidden", "agent_name": "无权限"})
    assert resp.status_code == 403
    assert resp.json()["code"] == "AUTH_003"

    admin_headers = auth(admin["access_token"])
    stats = httpx.get(f"{gw}/api/v1/audits/stats", headers=admin_headers).json()["data"]
    assert stats["by_resource"]

    agent_metrics = httpx.get(f"{gw}/api/v1/agentops/agents", headers=admin_headers).json()["data"]
    assert agent_metrics
    alerts = httpx.get(f"{gw}/api/v1/agentops/alerts", headers=admin_headers).json()["data"]
    assert alerts


def test_gateway_security_and_observability(gw, admin):
    headers = auth(admin["access_token"])
    # 网关剥离客户端伪造的租户头，服务端只信任 Token 中的租户
    resp = httpx.get(f"{gw}/api/v1/iam/me",
                     headers={**headers, "x-tenant-id": "00000000-0000-0000-0000-000000000000"})
    assert resp.status_code == 200
    assert resp.headers["x-content-type-options"] == "nosniff"
    assert resp.headers["x-frame-options"] == "DENY"
    assert resp.headers["x-trace-id"]

    contract = httpx.get(f"{gw}/openapi.json").json()
    assert contract["openapi"] == "3.1.0"
    assert len(contract["paths"]) >= 50
    assert contract["components"]["securitySchemes"]["BearerAuth"]["scheme"] == "bearer"

    metrics = httpx.get(f"{gw}/metrics").text
    assert "eap_http_requests_total" in metrics
    assert 'service="gateway"' in metrics
