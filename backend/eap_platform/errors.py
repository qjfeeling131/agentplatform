"""统一错误码与异常。错误码遵循平台契约：AUTH_*、TENANT_*、RESOURCE_*、SYSTEM_*。"""

HTTP_STATUS = {
    "AUTH_001": 401,
    "AUTH_002": 401,
    "AUTH_003": 403,
    "TENANT_001": 404,
    "TENANT_002": 403,
    "TENANT_003": 403,
    "RESOURCE_001": 404,
    "VALIDATION_001": 400,
    "CONFLICT_001": 409,
    "UPSTREAM_001": 502,
    "SYSTEM_001": 500,
}


class ApiError(Exception):
    def __init__(self, code: str, message: str, status: int = None, details=None):
        super().__init__(message)
        self.code = code
        self.message = message
        self.status = status or HTTP_STATUS.get(code, 400)
        self.details = details

    @staticmethod
    def unauthenticated(message: str = "未认证或登录已过期"):
        return ApiError("AUTH_001", message)

    @staticmethod
    def token_expired(message: str = "登录已过期，请重新登录"):
        return ApiError("AUTH_002", message)

    @staticmethod
    def forbidden(message: str = "当前身份无权执行该操作"):
        return ApiError("AUTH_003", message)

    @staticmethod
    def tenant_missing(message: str = "租户不存在"):
        return ApiError("TENANT_001", message)

    @staticmethod
    def tenant_invalid(message: str = "租户已停用或无效"):
        return ApiError("TENANT_002", message)

    @staticmethod
    def tenant_violation(message: str = "跨租户数据访问被拒绝"):
        return ApiError("TENANT_003", message)

    @staticmethod
    def not_found(message: str = "资源不存在"):
        return ApiError("RESOURCE_001", message)

    @staticmethod
    def bad(message: str = "请求参数不合法"):
        return ApiError("VALIDATION_001", message)

    @staticmethod
    def conflict(message: str = "资源已存在或状态冲突"):
        return ApiError("CONFLICT_001", message)

    @staticmethod
    def upstream(message: str = "下游服务不可用"):
        return ApiError("UPSTREAM_001", message)
