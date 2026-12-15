"""OpenAPI 契约测试：聚合规范完整、包含安全方案与统一错误响应。"""
import sys
from pathlib import Path

BACKEND = Path(__file__).resolve().parents[1]
sys.path.insert(0, str(BACKEND))

from eap_platform.openapi import SERVICES, load_service_spec, merged_spec  # noqa: E402


def test_every_service_exposes_openapi_31():
    for name in SERVICES:
        spec = load_service_spec(name)
        assert spec["openapi"].startswith("3.1")
        assert "BearerAuth" in spec["components"]["securitySchemes"]
        assert "ErrorEnvelope" in spec["components"]["schemas"]
        methods = {m for ops in spec["paths"].values() for m in ops}
        assert methods & {"get", "post", "put", "delete"}


def test_merged_spec_covers_all_public_services():
    spec = merged_spec()
    assert spec["openapi"] == "3.1.0"
    assert len(spec["paths"]) >= 50
    tags = {tag["name"] for tag in spec["tags"]}
    assert tags == set(SERVICES)
    assert "/api/v1/agent-execution/executions" in spec["paths"]
    token_op = spec["paths"]["/api/v1/iam/token"]["post"]
    assert token_op["security"] == []
    protected = spec["paths"]["/api/v1/agent-registry/agents"]["get"]
    assert protected["security"] == [{"BearerAuth": []}]
    assert "401" in protected["responses"]
