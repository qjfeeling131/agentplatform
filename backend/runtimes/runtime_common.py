"""双引擎统一 Runtime 协议的公共实现。

Adapter 对外暴露 createExecution / startExecution / getExecution / cancelExecution /
streamExecution / getExecutionResult / healthCheck，AEP 只依赖该协议。

默认使用内置模拟器；配置 DSH_BASE_URL / LANGGRAPH_BASE_URL 后，Adapter 会把同一套
协议请求转发给真实引擎，平台侧无需修改。
"""
import json
import os
import threading
import time
import uuid
from datetime import datetime, timezone

import httpx

from eap_platform import config
from eap_platform.errors import ApiError
from eap_platform.response import current_trace_id


def now_iso() -> str:
    return datetime.now(timezone.utc).isoformat(timespec="milliseconds").replace("+00:00", "Z")


class ExecutionRecord:
    def __init__(self, payload: dict):
        self.id = payload.get("execution_id") or ("exec_" + uuid.uuid4().hex)
        self.tenant_id = payload.get("tenant_id") or ""
        self.agent_id = payload.get("agent_id") or ""
        self.agent_version_id = payload.get("agent_version_id") or ""
        self.user_id = payload.get("user_id") or ""
        self.session_id = payload.get("session_id") or ""
        self.trace_id = payload.get("trace_id") or ("trace_" + uuid.uuid4().hex[:16])
        self.definition = payload.get("definition") or {}
        self.input = payload.get("input") or {}
        self.config = payload.get("config") or {}
        self.status = "PENDING"
        self.events = []
        self.usage = {"prompt_tokens": 0, "completion_tokens": 0, "total_tokens": 0}
        self.result = None
        self.error = None
        self.cancelled = threading.Event()
        self.started_at = None
        self.finished_at = None
        self._lock = threading.Lock()
        self._seq = 0

    def add_event(self, event_type: str, payload: dict = None):
        with self._lock:
            self._seq += 1
            self.events.append({
                "event_id": f"evt_{uuid.uuid4().hex[:12]}",
                "execution_id": self.id,
                "tenant_id": self.tenant_id,
                "agent_id": self.agent_id,
                "engine": self.engine,
                "event_type": event_type,
                "trace_id": self.trace_id,
                "timestamp": now_iso(),
                "seq": self._seq,
                "payload": payload or {},
            })

    def snapshot(self) -> dict:
        return {
            "execution_id": self.id,
            "tenant_id": self.tenant_id,
            "agent_id": self.agent_id,
            "agent_version_id": self.agent_version_id,
            "engine": self.engine,
            "status": self.status,
            "trace_id": self.trace_id,
            "usage": self.usage,
            "result": self.result,
            "error": self.error,
            "started_at": self.started_at,
            "finished_at": self.finished_at,
            "event_count": len(self.events),
        }

    def refresh(self):
        """本地记录无需刷新；远程记录覆盖该方法拉取最新状态。"""
        return self


class RuntimeAdapter:
    engine = "GENERIC"
    version = "1.0"

    def __init__(self):
        self.records = {}
        self._lock = threading.Lock()
        self.speed = float(os.getenv("EAP_RUNTIME_SPEED", "0.2"))

    # --- 协议实现 -------------------------------------------------------
    def create(self, payload: dict) -> ExecutionRecord:
        record = ExecutionRecord(payload)
        record.engine = self.engine
        with self._lock:
            self.records[record.id] = record
        record.add_event("EXECUTION_CREATED", {"engine": self.engine, "version": self.version})
        return record

    def get(self, execution_id: str) -> ExecutionRecord:
        record = self.records.get(execution_id)
        if record is None:
            raise KeyError(execution_id)
        return record

    def start(self, execution_id: str):
        record = self.get(execution_id)
        if record.status != "PENDING":
            return record
        record.status = "QUEUED"
        record.add_event("EXECUTION_QUEUED")
        threading.Thread(target=self._run, args=(record,), daemon=True).start()
        return record

    def cancel(self, execution_id: str):
        record = self.get(execution_id)
        if record.status in ("SUCCEEDED", "FAILED", "CANCELLED"):
            return record
        record.cancelled.set()
        record.status = "CANCELLED"
        record.finished_at = now_iso()
        record.add_event("EXECUTION_CANCELLED")
        return record

    def _run(self, record: ExecutionRecord):
        record.status = "RUNNING"
        record.started_at = now_iso()
        record.add_event("EXECUTION_STARTED", {"engine": self.engine})
        try:
            steps = self.steps(record)
            for step in steps:
                if record.cancelled.is_set():
                    return
                time.sleep(self.speed)
                if record.cancelled.is_set():
                    return
                step(record)
            if record.cancelled.is_set():
                return
            record.status = "SUCCEEDED"
            record.finished_at = now_iso()
            record.add_event("EXECUTION_COMPLETED", {
                "status": "SUCCEEDED", "usage": record.usage, "result": record.result,
            })
        except Exception as exc:  # 引擎内部异常统一转为 FAILED
            record.status = "FAILED"
            record.error = str(exc)
            record.finished_at = now_iso()
            record.add_event("EXECUTION_FAILED", {"error": str(exc)})

    # --- 引擎差异由子类提供 --------------------------------------------
    def steps(self, record: ExecutionRecord):
        raise NotImplementedError

    @property
    def health(self):
        return {"status": "ok", "engine": self.engine, "version": self.version,
                "active_executions": sum(1 for r in self.records.values()
                                         if r.status in ("PENDING", "QUEUED", "RUNNING")),
                "time": now_iso()}


class RemoteExecutionRecord:
    """真实引擎执行的本地视图：每次读取都从引擎拉取最新快照与事件。"""

    def __init__(self, adapter: "RemoteRuntimeAdapter", execution_id: str):
        self.adapter = adapter
        self.id = execution_id
        self.events = []
        self.status = "PENDING"
        self.result = None
        self.usage = {}
        self.error = None
        self._data = {}

    def _apply(self, data: dict):
        self._data = data or {}
        self.status = self._data.get("status") or self.status
        self.result = self._data.get("result")
        self.usage = self._data.get("usage") or {}
        self.error = self._data.get("error")

    def refresh(self):
        self._apply(self.adapter._get(f"/internal/executions/{self.id}"))
        try:
            events = self.adapter._get(f"/internal/executions/{self.id}/events?after=0")
        except Exception:
            events = {"events": [], "status": self.status}
        self.events = events.get("events") or []
        return self

    def snapshot(self) -> dict:
        if self._data:
            return self._data
        return {"execution_id": self.id, "status": self.status, "result": self.result,
                "usage": self.usage, "error": self.error, "event_count": len(self.events)}


class RemoteRuntimeAdapter:
    """把真实引擎适配为统一 Runtime 协议。"""

    def __init__(self, engine: str, base_url: str, version: str = "external"):
        self.engine = engine
        self.version = version
        self.base_url = base_url.rstrip("/")
        self._client = httpx.Client(timeout=30.0, trust_env=False)

    def _headers(self) -> dict:
        return {
            "x-internal-token": config.internal_token(),
            "x-trace-id": current_trace_id() or "trace_adapter",
        }

    def _request(self, method: str, path: str, body=None):
        try:
            response = self._client.request(method, self.base_url + path,
                                            headers=self._headers(), json=body)
        except Exception as exc:
            raise ApiError.upstream(f"真实引擎不可用：{exc}")
        if response.status_code == 404:
            raise KeyError(path)
        if response.status_code >= 400:
            raise ApiError.upstream(f"真实引擎返回 {response.status_code}: {response.text[:300]}")
        payload = response.json()
        return payload.get("data", payload)

    def _get(self, path: str, default=None):
        try:
            return self._request("GET", path)
        except KeyError:
            if default is not None:
                return default
            raise
        except ApiError:
            if default is not None:
                return default
            raise

    def _post(self, path: str, body=None):
        return self._request("POST", path, body or {})

    def create(self, payload: dict) -> RemoteExecutionRecord:
        data = self._post("/internal/executions", payload)
        record = RemoteExecutionRecord(self, data.get("execution_id") or "")
        record._apply(data)
        return record

    def start(self, execution_id: str) -> RemoteExecutionRecord:
        self._post(f"/internal/executions/{execution_id}/start", {})
        return self.get(execution_id)

    def get(self, execution_id: str) -> RemoteExecutionRecord:
        return RemoteExecutionRecord(self, execution_id).refresh()

    def cancel(self, execution_id: str) -> RemoteExecutionRecord:
        self._post(f"/internal/executions/{execution_id}/cancel", {})
        return self.get(execution_id)

    @property
    def health(self):
        try:
            info = self._request("GET", "/internal/engines/info")
            return {"status": "ok", "engine": self.engine, "version": self.version,
                    "info": info, "time": now_iso()}
        except Exception as exc:
            return {"status": "down", "engine": self.engine, "version": self.version,
                    "error": str(exc), "time": now_iso()}
