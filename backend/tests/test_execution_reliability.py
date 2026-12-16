"""AEP 运行时可靠性测试：有界监控线程池、队列满拒绝、适配器幂等重试。"""
import sys
import threading
from pathlib import Path

import pytest

BACKEND = Path(__file__).resolve().parents[1]
sys.path.insert(0, str(BACKEND))

from eap_platform.errors import ApiError  # noqa: E402
from services.agent_execution import main as agent_execution  # noqa: E402
from services.agent_execution.main import BoundedMonitorExecutor, post_with_retry  # noqa: E402


def test_executor_runs_submitted_task():
    executor = BoundedMonitorExecutor(workers=2, queue_size=4)
    executor.start()
    done = threading.Event()
    results = []

    def work(value):
        results.append(value)
        done.set()

    executor.submit(work, 42)
    assert done.wait(2.0)
    assert results == [42]


def test_executor_rejects_when_queue_full():
    # 不启动 worker，队列不会被消费，便于稳定打满验证有界拒绝。
    executor = BoundedMonitorExecutor(workers=1, queue_size=1)
    executor.submit(lambda: None)
    with pytest.raises(ApiError) as exc:
        executor.submit(lambda: None)
    assert exc.value.status == 503


class _FakeClient:
    def __init__(self, failures_before_success):
        self.calls = 0
        self.failures_before_success = failures_before_success

    def post(self, url, body, extra_headers=None):
        self.calls += 1
        if self.calls <= self.failures_before_success:
            raise ApiError.upstream("引擎暂不可用")
        return {"ok": True}


def test_post_with_retry_succeeds_after_transient_failures(monkeypatch):
    fake = _FakeClient(failures_before_success=2)
    monkeypatch.setattr(agent_execution, "client", fake)
    monkeypatch.setattr(agent_execution.time, "sleep", lambda _seconds: None)

    assert post_with_retry("http://adapter/internal/executions", {}) == {"ok": True}
    assert fake.calls == 3


def test_post_with_retry_raises_after_exhausting_attempts(monkeypatch):
    fake = _FakeClient(failures_before_success=99)
    monkeypatch.setattr(agent_execution, "client", fake)
    monkeypatch.setattr(agent_execution.time, "sleep", lambda _seconds: None)

    with pytest.raises(ApiError):
        post_with_retry("http://adapter/internal/executions", {}, attempts=2)
    assert fake.calls == 2
