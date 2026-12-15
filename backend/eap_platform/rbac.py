"""RBAC 角色与权限定义。权限采用 resource:action 形式。"""

ROLE_LABELS = {
    "platform_admin": "平台管理员",
    "tenant_admin": "租户管理员",
    "agent_pm": "Agent 产品经理",
    "agent_dev": "Agent 开发工程师",
    "agent_qa": "Agent 测试人员",
    "release_manager": "Agent 发布管理员",
    "business_user": "业务使用者",
    "auditor": "审计人员",
}

ROLE_PERMISSIONS = {
    "platform_admin": ["*"],
    "tenant_admin": ["*"],
    "agent_pm": [
        "agent:read", "agent:write", "agent:test", "execution:invoke", "execution:read",
        "registry:read", "registry:write", "catalog:read", "catalog:write",
        "release:read", "metric:read", "tenant:read", "user:read", "file:read", "file:write",
        "notification:send", "audit:read",
    ],
    "agent_dev": [
        "agent:read", "agent:write", "agent:test", "execution:invoke", "execution:read",
        "registry:read", "registry:write", "catalog:read", "catalog:write",
        "release:read", "metric:read", "tenant:read", "user:read",
        "file:read", "file:write", "notification:send", "audit:read",
    ],
    "agent_qa": [
        "agent:read", "agent:test", "execution:invoke", "execution:read",
        "registry:read", "catalog:read", "release:read", "metric:read", "audit:read",
    ],
    "release_manager": [
        "agent:read", "registry:read", "release:read", "release:write",
        "release:approve", "release:rollback", "execution:read", "metric:read",
        "audit:read", "notification:send",
    ],
    "business_user": ["agent:read", "execution:invoke", "execution:read", "file:read", "file:write"],
    "auditor": [
        "agent:read", "registry:read", "release:read", "execution:read", "metric:read",
        "audit:read", "user:read", "tenant:read", "catalog:read",
    ],
}


def permissions_of(role_codes) -> list:
    if isinstance(role_codes, str):
        role_codes = [role_codes]
    perms = []
    for code in role_codes or []:
        for perm in ROLE_PERMISSIONS.get(code, []):
            if perm not in perms:
                perms.append(perm)
    return perms


def has_permission(permissions, required: str) -> bool:
    for perm in permissions or []:
        if perm == "*" or perm == required:
            return True
        if perm.endswith(":*") and required.startswith(perm[:-1]):
            return True
    return False


def role_label(role_code: str) -> str:
    return ROLE_LABELS.get(role_code, role_code)
