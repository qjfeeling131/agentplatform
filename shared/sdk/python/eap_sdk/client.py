"""EAP Agent 平台 Python SDK：统一网关调用、Token 管理、执行与 SSE 流式读取。"""
import json
from typing import Iterator, Optional

import httpx

TERMINAL_STATUSES = {"SUCCEEDED", "FAILED", "CANCELLED"}


class EapApiError(Exception):
    """平台统一错误：对应响应结构 {code,message,trace_id}。"""

    def __init__(self, code: str, message: str, status: int = 0, trace_id: str = "", payload=None):
        self.code = code
        self.message = message
        self.status = status
        self.trace_id = trace_id
        self.payload = payload
        super().__init__(f"[{status}] {code}: {message} (trace_id={trace_id})")


class EapClient:
    """Agent 平台客户端。默认指向网关，所有业务接口均通过网关访问。"""

    def __init__(self, base_url: str = "http://localhost:3000", token: Optional[str] = None,
                 timeout: float = 30.0, transport: httpx.BaseTransport = None):
        self.base_url = base_url.rstrip("/")
        self._client = httpx.Client(base_url=self.base_url, timeout=timeout, trust_env=False,
                                    transport=transport,
                                    headers={"Accept": "application/json"})
        if token:
            self.set_token(token)
        self.login_result: dict = {}

    # -- 基础设施 ---------------------------------------------------------
    def close(self):
        self._client.close()

    def __enter__(self):
        return self

    def __exit__(self, *_exc):
        self.close()

    def set_token(self, token: str):
        self._client.headers["Authorization"] = f"Bearer {token}"

    @property
    def token(self) -> str:
        auth = self._client.headers.get("Authorization", "")
        return auth[7:] if auth.lower().startswith("bearer ") else ""

    def _decode(self, response: httpx.Response):
        if not response.content:
            return {}
        try:
            return response.json()
        except ValueError:
            return {"raw": response.text}

    def _request(self, method: str, path: str, **kwargs):
        response = self._client.request(method, path, **kwargs)
        body = self._decode(response)
        if response.status_code >= 400:
            raise EapApiError(body.get("code", "SYSTEM_001"), body.get("message", response.text),
                              response.status_code, body.get("trace_id", ""), body)
        if isinstance(body, dict) and body.get("code") not in (None, "SUCCESS"):
            raise EapApiError(body.get("code"), body.get("message", ""), response.status_code,
                              body.get("trace_id", ""), body)
        if isinstance(body, dict) and "data" in body:
            return body["data"]
        return body

    # -- 身份 -------------------------------------------------------------
    def login(self, username: str, password: str, tenant_id: Optional[str] = None) -> dict:
        payload = {"username": username, "password": password}
        if tenant_id:
            payload["tenant_id"] = tenant_id
        data = self._request("POST", "/api/v1/iam/token", json=payload)
        self.login_result = data
        self.set_token(data["access_token"])
        return data

    def refresh(self) -> dict:
        data = self._request("POST", "/api/v1/iam/token/refresh",
                             json={"refresh_token": self.login_result.get("refresh_token", "")})
        self.login_result = data
        self.set_token(data["access_token"])
        return data

    def me(self) -> dict:
        return self._request("GET", "/api/v1/iam/me")

    def logout(self) -> dict:
        return self._request("POST", "/api/v1/iam/logout",
                             json={"refresh_token": self.login_result.get("refresh_token", "")})

    # -- Agent 注册与生命周期 ----------------------------------------------
    def list_agents(self, page: int = 1, page_size: int = 20) -> dict:
        return self._request("GET", "/api/v1/agent-registry/agents",
                             params={"page": page, "page_size": page_size})

    def create_agent(self, agent_code: str, agent_name: str, engine_type: str = "DSH",
                     description: str = "", model_config: Optional[dict] = None,
                     skills: Optional[list] = None, tools: Optional[list] = None) -> dict:
        return self._request("POST", "/api/v1/agent-registry/agents", json={
            "agent_code": agent_code, "agent_name": agent_name, "engine_type": engine_type,
            "description": description, "model_config": model_config or {},
            "skills": skills or [], "tools": tools or [],
        })

    def create_version(self, agent_id: str, version: Optional[str] = None,
                       engine_type: Optional[str] = None) -> dict:
        payload = {}
        if version:
            payload["version"] = version
        if engine_type:
            payload["engine_type"] = engine_type
        return self._request("POST", f"/api/v1/agent-registry/agents/{agent_id}/versions", json=payload)

    def published_agents(self) -> list:
        return self._request("GET", "/api/v1/agent-lifecycle/published")

    def submit(self, agent_id: str) -> dict:
        return self._request("POST", f"/api/v1/agent-lifecycle/agents/{agent_id}/submit", json={})

    def approve(self, agent_id: str) -> dict:
        return self._request("POST", f"/api/v1/agent-lifecycle/agents/{agent_id}/approve", json={})

    def publish(self, agent_id: str, version_id: Optional[str] = None,
                traffic_percentage: int = 100) -> dict:
        payload = {"traffic_percentage": traffic_percentage}
        if version_id:
            payload["version_id"] = version_id
        return self._request("POST", f"/api/v1/agent-lifecycle/agents/{agent_id}/publish", json=payload)

    def offline(self, agent_id: str, reason: str = "") -> dict:
        return self._request("POST", f"/api/v1/agent-lifecycle/agents/{agent_id}/offline",
                             json={"reason": reason})

    # -- 执行 -------------------------------------------------------------
    def create_execution(self, agent_id: str, input: Optional[dict] = None,
                         session_id: Optional[str] = None) -> dict:
        payload = {"agent_id": agent_id, "input": input or {"message": ""}}
        if session_id:
            payload["session_id"] = session_id
        return self._request("POST", "/api/v1/agent-execution/executions", json=payload)

    def get_execution(self, execution_id: str) -> dict:
        return self._request("GET", f"/api/v1/agent-execution/executions/{execution_id}")

    def get_result(self, execution_id: str) -> dict:
        return self._request("GET", f"/api/v1/agent-execution/executions/{execution_id}/result")

    def cancel(self, execution_id: str) -> dict:
        return self._request("POST", f"/api/v1/agent-execution/executions/{execution_id}/cancel", json={})

    def engines(self) -> list:
        return self._request("GET", "/api/v1/agent-execution/engines")

    def stream(self, execution_id: str, after: int = 0) -> Iterator[dict]:
        """读取执行事件流（SSE）。每个元素是一条事件 payload。"""
        path = f"/api/v1/agent-execution/executions/{execution_id}/stream"
        with self._client.stream("GET", path, params={"after": after}) as response:
            if response.status_code >= 400:
                raw = response.read()
                body = {}
                if raw:
                    try:
                        body = json.loads(raw)
                    except ValueError:
                        body = {"message": raw.decode("utf-8", "ignore")[:300]}
                raise EapApiError(body.get("code", "SYSTEM_001"),
                                  body.get("message", f"HTTP {response.status_code}"),
                                  response.status_code, body.get("trace_id", ""), body)
            data_lines = []

            def flush():
                if not data_lines:
                    return None
                raw = "\n".join(data_lines)
                data_lines.clear()
                try:
                    return json.loads(raw)
                except ValueError:
                    return {"raw": raw}

            for line in response.iter_lines():
                if line == "":
                    event = flush()
                    if event is not None:
                        yield event
                    continue
                if line.startswith(":"):
                    continue
                field, _, value = line.partition(":")
                if field == "data":
                    data_lines.append(value[1:] if value.startswith(" ") else value)
            event = flush()
            if event is not None:
                yield event

    def wait(self, execution_id: str, timeout: float = 120.0, interval: float = 0.3) -> dict:
        import time

        deadline = time.time() + timeout
        while True:
            task = self.get_execution(execution_id)
            if task.get("status") in TERMINAL_STATUSES:
                return task
            if time.time() > deadline:
                raise TimeoutError(f"执行 {execution_id} 在 {timeout}s 内未结束")
            time.sleep(interval)

    def run(self, agent_id: str, input: Optional[dict] = None, timeout: float = 120.0,
            session_id: Optional[str] = None) -> dict:
        """创建执行、等待结束并返回结果。"""
        created = self.create_execution(agent_id, input, session_id)
        execution_id = created["execution_id"]
        task = self.wait(execution_id, timeout)
        result = self.get_result(execution_id)
        return {"execution": task, "result": result}

    # -- 运营 -------------------------------------------------------------
    def agentops_overview(self, days: int = 30) -> dict:
        return self._request("GET", "/api/v1/agentops/overview", params={"days": days})

    def agentops_alerts(self) -> list:
        return self._request("GET", "/api/v1/agentops/alerts")

    def agentops_usage(self, days: int = 30) -> dict:
        return self._request("GET", "/api/v1/agentops/usage", params={"days": days})
