"""Transactional Outbox：与业务数据同事务写入事件，后台 Worker 可靠投递。

首期不引入 Kafka：事件写入 event_outbox 表，由 Worker 扫描并投递到
审计服务（audit.* 事件）与 AgentOps（执行与用量事件），失败重试并进入死信。
"""
import json
import threading
import time

from . import client
from .metrics import record_outbox
from .tools import new_id, now_iso


def enqueue(session, aggregate_type: str, aggregate_id: str, tenant_id: str,
            event_type: str, payload: dict):
    session.execute(
        """INSERT INTO event_outbox
               (id, aggregate_type, aggregate_id, tenant_id, event_type, payload, status, retry_count, created_at)
           VALUES (%s, %s, %s, %s, %s, %s::jsonb, 'PENDING', 0, NOW())""",
        (
            new_id(), aggregate_type, str(aggregate_id or ""), tenant_id,
            event_type, json.dumps(payload, ensure_ascii=False, default=str),
        ),
    )


class OutboxWorker:
    def __init__(self, db, service_name: str, interval: float = 1.0, batch: int = 20, max_retry: int = 10):
        self.db = db
        self.service_name = service_name
        self.interval = interval
        self.batch = batch
        self.max_retry = max_retry
        self._stop = threading.Event()
        self._thread = None

    def start(self):
        if self._thread and self._thread.is_alive():
            return
        self._stop.clear()
        self._thread = threading.Thread(target=self._run, name=f"outbox-{self.service_name}", daemon=True)
        self._thread.start()

    def stop(self):
        self._stop.set()
        if self._thread:
            self._thread.join(timeout=3)

    def _run(self):
        while not self._stop.is_set():
            try:
                self._process()
            except Exception as exc:  # 数据库暂不可用时保持静默重试
                print(f"[outbox:{self.service_name}] {exc!r}", flush=True)
            self._stop.wait(self.interval)

    def _process(self):
        with self.db.session(system=True) as s:
            rows = s.fetch_all(
                """SELECT * FROM event_outbox
                   WHERE status = 'PENDING'
                     AND (next_retry_at IS NULL OR next_retry_at <= NOW())
                   ORDER BY created_at
                   LIMIT %s
                   FOR UPDATE SKIP LOCKED""",
                (self.batch,),
            )
            for row in rows:
                try:
                    self._publish(row)
                    record_outbox(self.service_name, True)
                    s.execute(
                        "UPDATE event_outbox SET status='PUBLISHED', published_at=NOW(), retry_count=retry_count+1 WHERE id=%s",
                        (row["id"],),
                    )
                except Exception as exc:
                    record_outbox(self.service_name, False)
                    retry = int(row.get("retry_count") or 0) + 1
                    status = "DEAD" if retry >= self.max_retry else "PENDING"
                    backoff = min(300, 2 ** min(retry, 8))
                    s.execute(
                        """UPDATE event_outbox
                           SET status=%s, retry_count=%s,
                               next_retry_at=NOW() + (%s || ' seconds')::interval
                           WHERE id=%s""",
                        (status, retry, backoff, row["id"]),
                    )
                    print(f"[outbox:{self.service_name}] publish failed {row['event_type']}: {exc!r}", flush=True)

    def _publish(self, row):
        payload = row.get("payload")
        if isinstance(payload, str):
            payload = json.loads(payload or "{}")
        # 统一 JSON 化，避免 UUID/日期等类型在内部调用时无法序列化
        payload = json.loads(json.dumps(payload, ensure_ascii=False, default=str))
        event = {
            "event_id": str(row["id"]),
            "aggregate_type": row["aggregate_type"],
            "aggregate_id": str(row["aggregate_id"] or ""),
            "tenant_id": str(row["tenant_id"]) if row.get("tenant_id") else "",
            "event_type": row["event_type"],
            "payload": payload,
            "occurred_at": now_iso(),
            "source_service": self.service_name,
        }
        event_type = row["event_type"] or ""
        if event_type.startswith("audit."):
            url = client.service("audit", "/internal/audits/events")
            client.post(url, event, {"x-tenant-id": event["tenant_id"]})
        else:
            url = client.service("agentops", "/internal/events")
            client.post(url, {"events": [event]}, {"x-tenant-id": event["tenant_id"]})
