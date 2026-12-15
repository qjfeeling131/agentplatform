"""集成测试基础设施：启动完整服务集群（独立测试端口与独立测试数据库）。"""
import importlib
import os
import sys
import threading
import time
from pathlib import Path

import httpx
import pytest
import uvicorn

BACKEND = Path(__file__).resolve().parents[1]
sys.path.insert(0, str(BACKEND))

GATEWAY_PORT = 13000

SERVICES = [
    ("iam", "services.iam.main", 15201),
    ("user", "services.user.main", 15202),
    ("tenant", "services.tenant.main", 15203),
    ("file", "services.file.main", 15204),
    ("notification", "services.notification.main", 15205),
    ("audit", "services.audit.main", 15206),
    ("agent-registry", "services.agent_registry.main", 15211),
    ("agent-lifecycle", "services.agent_lifecycle.main", 15212),
    ("agent-execution", "services.agent_execution.main", 15213),
    ("agentops", "services.agentops.main", 15214),
    ("release-manager", "services.release_manager.main", 15215),
    ("dsh-adapter", "runtimes.dsh_adapter.main", 15221),
    ("langgraph-adapter", "runtimes.langgraph_adapter.main", 15222),
    ("gateway", "services.gateway.main", GATEWAY_PORT),
]

TEST_DB_PREFIX = "eap_test_"


def _env_key(name: str) -> str:
    return name.upper().replace("-", "_")


@pytest.fixture(scope="session", autouse=True)
def test_env(tmp_path_factory):
    for name, _module, port in SERVICES:
        os.environ[f"EAP_{_env_key(name)}_URL"] = f"http://127.0.0.1:{port}"
    for name, _module, _port in SERVICES:
        if name != "gateway":
            os.environ[f"EAP_DB_NAME_{_env_key(name)}"] = f"{TEST_DB_PREFIX}{name.replace('-', '_')}"
    os.environ.update({
        "EAP_PG_HOST": os.getenv("EAP_TEST_PG_HOST", "127.0.0.1"),
        "EAP_PG_PORT": os.getenv("EAP_TEST_PG_PORT", "5433"),
        "EAP_PG_USER": os.getenv("EAP_TEST_PG_USER", "eap"),
        "EAP_PG_PASSWORD": os.getenv("EAP_TEST_PG_PASSWORD", "eap123456"),
        "EAP_PG_MAINTENANCE_DB": "postgres",
        "EAP_DB_CONNECT_RETRIES": "60",
        "JWT_SECRET": "eap-test-jwt-secret",
        "EAP_INTERNAL_TOKEN": "eap-test-internal-token",
        "EAP_GATEWAY_RATE_LIMIT": "0",
        "EAP_RUNTIME_SPEED": "0.02",
        "EAP_FILE_DIR": str(tmp_path_factory.mktemp("files")),
    })
    return os.environ


def drop_test_databases():
    import psycopg
    from eap_platform import config
    names = [f"{TEST_DB_PREFIX}{name.replace('-', '_')}" for name, _m, _p in SERVICES if name != "gateway"]
    try:
        with psycopg.connect(config.pg_conninfo("postgres"), autocommit=True) as conn:
            for name in names:
                try:
                    conn.execute(f'DROP DATABASE IF EXISTS "{name}" WITH (FORCE)')
                except Exception:
                    pass
    except Exception:
        pass


@pytest.fixture(scope="session")
def stack(test_env):
    drop_test_databases()
    servers = []
    for name, module_name, port in SERVICES:
        module = importlib.import_module(module_name)
        config = uvicorn.Config(module.app, host="127.0.0.1", port=port,
                                log_level="error", lifespan="on")
        server = uvicorn.Server(config)
        thread = threading.Thread(target=server.run, daemon=True)
        thread.start()
        servers.append((name, server, thread))

    deadline = time.time() + 180
    for name, _module, port in SERVICES:
        while time.time() < deadline:
            try:
                resp = httpx.get(f"http://127.0.0.1:{port}/health", timeout=2.0)
                if resp.status_code == 200:
                    break
            except Exception:
                time.sleep(0.5)
        else:
            raise RuntimeError(f"服务 {name} 启动超时")

    yield {"gateway": f"http://127.0.0.1:{GATEWAY_PORT}"}

    for _name, server, _thread in servers:
        server.should_exit = True
    time.sleep(2)
    if not os.getenv("EAP_KEEP_TEST_DB"):
        drop_test_databases()


# ------------------------------ 测试工具 ------------------------------
def login(gateway: str, username: str, password: str = "eap123456", tenant_id: str = None) -> dict:
    payload = {"username": username, "password": password}
    if tenant_id:
        payload["tenant_id"] = tenant_id
    resp = httpx.post(f"{gateway}/api/v1/iam/token", json=payload, timeout=30)
    body = resp.json()
    assert resp.status_code == 200, body
    return body["data"]


def auth(token: str) -> dict:
    return {"Authorization": f"Bearer {token}"}


def wait_until(fn, timeout: float = 20.0, interval: float = 0.3):
    deadline = time.time() + timeout
    last = None
    while time.time() < deadline:
        try:
            value = fn()
            if value:
                return value
            last = value
        except Exception as exc:
            last = exc
        time.sleep(interval)
    raise AssertionError(f"等待条件超时：{last}")


def internal_headers():
    return {"x-internal-token": os.environ["EAP_INTERNAL_TOKEN"]}
