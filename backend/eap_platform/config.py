"""平台统一配置：服务地址、数据库连接、JWT 与内部调用凭证。"""
import os

# 服务端口（本地开发默认值，可被环境变量覆盖）
SERVICE_PORTS = {
    "gateway": 3000,
    "iam": 5201,
    "user": 5202,
    "tenant": 5203,
    "file": 5204,
    "notification": 5205,
    "audit": 5206,
    "agent-registry": 5211,
    "agent-lifecycle": 5212,
    "agent-execution": 5213,
    "agentops": 5214,
    "release-manager": 5215,
    "dsh-adapter": 5221,
    "langgraph-adapter": 5222,
    # 公共交易服务（订单中心 / 支付中心 / 商品中心），容器内端口
    "order": 8081,
    "payment": 8082,
    "product": 8083,
}

# 每个微服务独立数据库（逻辑数据所有权）
SERVICE_DATABASES = {
    "iam": "agent_iam_db",
    "user": "agent_user_db",
    "tenant": "agent_tenant_db",
    "file": "agent_file_db",
    "notification": "agent_notification_db",
    "audit": "agent_audit_db",
    "agent-registry": "agent_registry_db",
    "agent-lifecycle": "agent_lifecycle_db",
    "agent-execution": "agent_execution_db",
    "agentops": "agent_ops_db",
    "release-manager": "agent_release_db",
}

JWT_ISSUER = "eap-iam"
JWT_ALGORITHM = "HS256"


def env(name: str, default: str = "") -> str:
    return os.getenv(name, default)


def jwt_secret() -> str:
    return env("JWT_SECRET", "eap-local-jwt-secret-2026")


def internal_token() -> str:
    return env("EAP_INTERNAL_TOKEN", "eap-local-internal-token")


def app_registry_url() -> str:
    return env("EAP_APP_REGISTRY_URL", "http://127.0.0.1:8084").rstrip("/")


def trade_internal_secret() -> str:
    return env("TRADE_INTERNAL_SECRET", "dev-internal-secret-change-me")


def app_access_timeout() -> float:
    return min(2.0, max(0.01, float(env("EAP_APP_ACCESS_TIMEOUT", "1.5"))))


def app_access_success_ttl() -> float:
    return max(0.0, float(env("EAP_APP_ACCESS_CACHE_SUCCESS_TTL", "60")))


def app_access_denial_ttl() -> float:
    return max(0.0, float(env("EAP_APP_ACCESS_CACHE_DENIAL_TTL", "10")))


def app_access_cache_max_entries() -> int:
    return max(1, int(env("EAP_APP_ACCESS_CACHE_MAX_ENTRIES", "1024")))


def access_token_ttl() -> int:
    return int(env("EAP_ACCESS_TOKEN_TTL", "43200"))  # 12 小时


def refresh_token_ttl() -> int:
    return int(env("EAP_REFRESH_TOKEN_TTL", "2592000"))  # 30 天


def service_url(name: str) -> str:
    override = env(f"EAP_{name.upper().replace('-', '_')}_URL")
    if override:
        return override.rstrip("/")
    return f"http://127.0.0.1:{SERVICE_PORTS[name]}"


def db_name(service: str) -> str:
    return env(f"EAP_DB_NAME_{service.upper().replace('-', '_')}") or SERVICE_DATABASES[service]


def pg_conninfo(database: str) -> str:
    host = env("EAP_PG_HOST", "127.0.0.1")
    port = env("EAP_PG_PORT", "5433")
    user = env("EAP_PG_USER", "eap")
    password = env("EAP_PG_PASSWORD", "eap123456")
    return f"host={host} port={port} user={user} password={password} dbname={database}"


def maintenance_db() -> str:
    return env("EAP_PG_MAINTENANCE_DB", "postgres")
