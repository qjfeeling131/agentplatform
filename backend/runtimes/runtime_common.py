"""双引擎统一 Runtime 协议的公共模拟实现。

Adapter 对外暴露 createExecution / startExecution / getExecution / cancelExecution /
streamExecution / getExecutionResult / healthCheck，AEP 只依赖该协议。
真实引擎接入时替换 _simulate 的步骤实现即可，协议保持不变。
"""
import json
import os
import threading
import time
import uuid
from datetime import datetime, timezone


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
