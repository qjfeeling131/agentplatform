"""SDK 契约测试：不依赖数据库，用 MockTransport 校验鉴权、错误映射与 SSE 解析。"""
import json
import sys
from pathlib import Path

import httpx
import pytest

SDK_PATH = Path(__file__).resolve().parents[2] / "shared" / "sdk" / "python"
sys.path.insert(0, str(SDK_PATH))

from eap_sdk import EapApiError, EapClient  # noqa: E402


def envelope(data, code="SUCCESS", message="success", trace="trace_test"):
    return {"code": code, "message": message, "data": data, "trace_id": trace}


def build_client(handler):
    return EapClient(base_url="http://gateway.test", transport=httpx.MockTransport(handler))


def test_login_sets_token_and_calls_me():
    seen = {}

    def handler(request: httpx.Request):
        if request.url.path == "/api/v1/iam/token":
            body = json.loads(request.content)
            assert body["username"] == "admin"
            return httpx.Response(200, json=envelope({
                "access_token": "token-abc", "refresh_token": "refresh-abc",
                "expires_in": 43200, "tenant_id": "t1", "user_id": "u1"}))
        if request.url.path == "/api/v1/iam/me":
            seen["authorization"] = request.headers.get("authorization")
            return httpx.Response(200, json=envelope({"username": "admin", "tenant_id": "t1"}))
        return httpx.Response(404, json=envelope(None, code="RESOURCE_001", message="not found"))

    with build_client(handler) as client:
        login = client.login("admin", "eap123456")
        assert login["access_token"] == "token-abc"
        assert client.token == "token-abc"
        me = client.me()
        assert me["tenant_id"] == "t1"
        assert seen["authorization"] == "Bearer token-abc"


def test_error_envelope_raises_eap_api_error():
    def handler(request: httpx.Request):
        return httpx.Response(403, json=envelope(None, code="AUTH_003", message="无权限",
                                                 trace="trace_denied"))

    with build_client(handler) as client:
        with pytest.raises(EapApiError) as exc:
            client.list_agents()
    assert exc.value.code == "AUTH_003"
    assert exc.value.status == 403
    assert exc.value.trace_id == "trace_denied"


def test_stream_parses_sse_events():
    sse = (
        "id: 1\nevent: EXECUTION_STARTED\ndata: "
        + json.dumps({"seq": 1, "event_type": "EXECUTION_STARTED", "payload": {"step": "start"}})
        + "\n\n"
        "id: 2\nevent: TOKEN\ndata: "
        + json.dumps({"seq": 2, "event_type": "TOKEN", "payload": {"text": "你好"}}, ensure_ascii=False)
        + "\n\n"
        "event: STREAM_CLOSED\ndata: {\"status\": \"SUCCEEDED\"}\n\n"
    )

    def handler(request: httpx.Request):
        assert request.url.path.endswith("/stream")
        assert request.url.params.get("after") == "0"
        return httpx.Response(200, content=sse.encode("utf-8"),
                              headers={"content-type": "text/event-stream"})

    with build_client(handler) as client:
        events = list(client.stream("exec-1"))
    assert [e.get("event_type") for e in events[:2]] == ["EXECUTION_STARTED", "TOKEN"]
    assert events[1]["payload"]["text"] == "你好"
    assert events[-1] == {"status": "SUCCEEDED"}


def test_run_waits_until_terminal_state():
    state = {"polls": 0}

    def handler(request: httpx.Request):
        path = request.url.path
        if path == "/api/v1/agent-execution/executions" and request.method == "POST":
            return httpx.Response(200, json=envelope({"execution_id": "exec-9", "status": "PENDING"}))
        if path == "/api/v1/agent-execution/executions/exec-9":
            state["polls"] += 1
            status = "RUNNING" if state["polls"] < 2 else "SUCCEEDED"
            return httpx.Response(200, json=envelope({"execution_id": "exec-9", "status": status}))
        if path.endswith("/result"):
            return httpx.Response(200, json=envelope({"execution_id": "exec-9", "status": "SUCCEEDED",
                                                      "result": {"answer": "ok"}}))
        return httpx.Response(404, json=envelope(None, code="RESOURCE_001"))

    with build_client(handler) as client:
        outcome = client.run("agent-1", {"message": "hi"}, timeout=5)
    assert outcome["execution"]["status"] == "SUCCEEDED"
    assert outcome["result"]["result"]["answer"] == "ok"
    assert state["polls"] >= 2
