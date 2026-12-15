"""导出 OpenAPI 3.1 契约到 docs/api/openapi。

用法：
    cd backend && python scripts/export_openapi.py
    cd backend && python scripts/export_openapi.py --out ../docs/api/openapi
"""
import argparse
import sys
from pathlib import Path

BACKEND = Path(__file__).resolve().parents[1]
sys.path.insert(0, str(BACKEND))

from eap_platform.openapi import dump_specs  # noqa: E402


def main() -> int:
    parser = argparse.ArgumentParser(description="导出 EAP 平台 OpenAPI 3.1 契约")
    parser.add_argument("--out", default=str(BACKEND.parent / "docs" / "api" / "openapi"))
    args = parser.parse_args()
    for path in dump_specs(args.out):
        print(f"[openapi] written {path}")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
