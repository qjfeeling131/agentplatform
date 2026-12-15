"""通用工具：ID、时间、密码哈希、分页、版本号。"""
import base64
import hashlib
import hmac
import json
import os
import uuid
from datetime import datetime, timedelta, timezone


def now_iso() -> str:
    return datetime.now(timezone.utc).isoformat(timespec="milliseconds").replace("+00:00", "Z")


def utcnow() -> datetime:
    return datetime.now(timezone.utc)


def days_ago(days: int, hour: int = 10, minute: int = 0) -> datetime:
    base = datetime.now(timezone.utc) - timedelta(days=days)
    return base.replace(hour=hour, minute=minute, second=0, microsecond=0)


def new_id(prefix: str = "") -> str:
    return prefix + str(uuid.uuid4())


def stable_uuid(*parts: str) -> str:
    return str(uuid.uuid5(uuid.NAMESPACE_URL, "eap:" + ":".join(parts)))


def as_uuid(value):
    """把外部输入统一为 UUID 字符串；非法值返回 None。"""
    if not value:
        return None
    try:
        return str(uuid.UUID(str(value)))
    except (ValueError, AttributeError):
        return None


def _b64e(raw: bytes) -> str:
    return base64.urlsafe_b64encode(raw).rstrip(b"=").decode()


def _b64d(text: str) -> bytes:
    return base64.urlsafe_b64decode(text + "=" * (-len(text) % 4))


def hash_password(password: str) -> str:
    salt = os.urandom(16)
    digest = hashlib.pbkdf2_hmac("sha256", password.encode(), salt, 50000)
    return f"pbkdf2$50000${_b64e(salt)}${_b64e(digest)}"


def verify_password(password: str, stored: str) -> bool:
    try:
        scheme, iterations, salt, digest = (stored or "").split("$")
        if scheme != "pbkdf2":
            return False
        calc = hashlib.pbkdf2_hmac("sha256", password.encode(), _b64d(salt), int(iterations))
        return hmac.compare_digest(_b64e(calc), digest)
    except Exception:
        return False


def sha256_text(value: str) -> str:
    return hashlib.sha256(str(value).encode()).hexdigest()


def new_opaque_token() -> str:
    return _b64e(os.urandom(32))


def version_bump(version: str) -> str:
    import re
    numbers = [int(item) for item in re.findall(r"\d+", str(version or ""))]
    if not numbers:
        return "1.0.1"
    while len(numbers) < 3:
        numbers.append(0)
    numbers[-1] += 1
    return ".".join(str(item) for item in numbers)


def parse_json_field(value, field: str = "payload", fallback=None):
    if value is None or value == "":
        return fallback if fallback is not None else {}
    if isinstance(value, (dict, list)):
        return value
    try:
        return json.loads(value)
    except Exception:
        raise ValueError(f"{field} 不是合法的 JSON")


def paging(page, page_size):
    try:
        page = int(page or 1)
    except (TypeError, ValueError):
        page = 1
    try:
        page_size = int(page_size or 20)
    except (TypeError, ValueError):
        page_size = 20
    page = max(1, page)
    page_size = min(100, max(1, page_size))
    return page, page_size, (page - 1) * page_size


def num(value, default=0):
    if isinstance(value, bool):
        return default
    if isinstance(value, (int, float)):
        return value
    try:
        return float(value)
    except (TypeError, ValueError):
        return default


def mask_secret(value: str) -> str:
    if not value:
        return ""
    if len(value) <= 6:
        return "****"
    return f"{value[:3]}****{value[-3:]}"
