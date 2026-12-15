"""生成依赖 SBOM（CycloneDX 1.5）与许可证台账，供验收与合规核查使用。

用法（仓库根目录执行）：
    python backend/scripts/generate_sbom.py

输出：
    docs/sbom/eap-sbom.json    CycloneDX 1.5 物料清单
    docs/sbom/licenses.md      许可证台账（含风险分级）

依赖来源：
    backend/requirements.txt   Python 运行时依赖（版本锁定）
    package-lock.json          前端工作区依赖（npm lockfile v3）

许可证解析优先级：License-Expression → License → Trove Classifier。
全程离线，不访问任何外部服务；依赖未安装时对应条目降级为 UNKNOWN 并在台账中提示。
"""
from __future__ import annotations

import hashlib
import json
import re
import sys
import uuid
from collections import Counter
from datetime import datetime, timezone
from pathlib import Path

ROOT = Path(__file__).resolve().parents[2]
REQUIREMENTS = ROOT / "backend" / "requirements.txt"
LOCKFILE = ROOT / "package-lock.json"
OUT_DIR = ROOT / "docs" / "sbom"

# 许可证分级：permissive 可自由分发；weak-copyleft 允许动态链接但需保留声明；copyleft 需评估（AGPL 默认禁止）
PERMISSIVE = {"MIT", "ISC", "BSD-2-Clause", "BSD-3-Clause", "Apache-2.0", "0BSD",
              "PSF-2.0", "Python-2.0", "CC0-1.0", "CC-BY-4.0", "Unlicense", "BlueOak-1.0.0"}
WEAK_COPYLEFT = {"LGPL-2.1", "LGPL-2.1-only", "LGPL-3.0", "LGPL-3.0-only",
                 "MPL-2.0", "EPL-2.0"}
FORBIDDEN = {"AGPL-3.0", "AGPL-3.0-only", "AGPL-3.0-or-later", "SSPL-1.0"}


def _normalize_license(raw: str) -> str:
    """把描述性许可证文本归一为 SPDX 风格标识，无法识别时保留原文。"""
    if not raw:
        return "UNKNOWN"
    text = raw.strip()
    # 常见长描述归一
    rules = [
        (r"\bMIT\b", "MIT"),
        (r"Apache Software License|Apache-2\.0|Apache License", "Apache-2.0"),
        (r"GNU Lesser General Public License v3|LGPLv3|LGPL-3\.0", "LGPL-3.0"),
        (r"GNU Lesser General Public License v2|LGPLv2|LGPL-2\.1", "LGPL-2.1"),
        (r"GNU Affero General Public License|AGPL", "AGPL-3.0"),
        (r"GNU General Public License v3|GPLv3", "GPL-3.0"),
        (r"GNU General Public License v2|GPLv2", "GPL-2.0"),
        (r"BSD License|BSD-3-Clause", "BSD-3-Clause"),
        (r"BSD-2-Clause", "BSD-2-Clause"),
        (r"\bISC\b", "ISC"),
        (r"Python Software Foundation|PSF-2\.0", "PSF-2.0"),
        (r"Mozilla Public License 2\.0|MPL-2\.0", "MPL-2.0"),
    ]
    for pattern, spdx in rules:
        if re.search(pattern, text, re.IGNORECASE):
            return spdx
    return text.splitlines()[0][:60]


def _risk(license_id: str) -> str:
    if license_id in FORBIDDEN:
        return "禁止"
    if license_id in WEAK_COPYLEFT:
        return "弱互惠"
    if license_id in PERMISSIVE:
        return "宽松"
    if license_id == "UNKNOWN":
        return "待确认"
    return "待评估"


def python_components() -> list[dict]:
    """解析锁定版本的 Python 依赖，并从已安装元数据补齐许可证。"""
    try:
        from importlib import metadata
    except ImportError:  # pragma: no cover - Python < 3.8
        metadata = None

    components = []
    if not REQUIREMENTS.exists():
        return components
    for line in REQUIREMENTS.read_text(encoding="utf-8").splitlines():
        line = line.strip()
        if not line or line.startswith("#"):
            continue
        if "==" not in line:
            name, version = line, "UNKNOWN"
        else:
            name, version = line.split("==", 1)
        name = name.split("[")[0].strip()
        version = version.strip()
        license_raw, source = "", "requirements.txt"
        if metadata is not None:
            try:
                dist = metadata.distribution(name)
                meta = dist.metadata
                license_raw = (meta.get("License-Expression") or meta.get("License") or "")
                if not license_raw:
                    for classifier in meta.get_all("Classifier") or []:
                        if classifier.startswith("License ::"):
                            license_raw = classifier.rsplit("::", 1)[-1].strip()
                            break
                source = "installed-metadata"
            except Exception:  # 依赖未安装时降级，不中断生成
                pass
        components.append({
            "type": "library",
            "bom-ref": f"pkg:pypi/{name}@{version}",
            "name": name,
            "version": version,
            "purl": f"pkg:pypi/{name.lower()}@{version}",
            "properties": [
                {"name": "eap:ecosystem", "value": "pypi"},
                {"name": "eap:license_source", "value": source},
            ],
        })
        components[-1]["_license"] = _normalize_license(license_raw)
    return components


def npm_components() -> list[dict]:
    """解析 npm lockfile v3 的 packages 段，跳过根包与工作区软链。"""
    components = []
    if not LOCKFILE.exists():
        return components
    data = json.loads(LOCKFILE.read_text(encoding="utf-8"))
    for key, entry in (data.get("packages") or {}).items():
        if not key.startswith("node_modules/"):
            continue
        if entry.get("link"):
            continue
        version = entry.get("version")
        if not version:
            continue
        name = key.split("node_modules/")[-1]
        license_raw = entry.get("license") or entry.get("licenses") or ""
        if isinstance(license_raw, list):
            license_raw = " OR ".join(str(item.get("type", "")) for item in license_raw)
        components.append({
            "type": "library",
            "bom-ref": f"pkg:npm/{name}@{version}",
            "name": name,
            "version": version,
            "purl": f"pkg:npm/{name}@{version}",
            "properties": [
                {"name": "eap:ecosystem", "value": "npm"},
                {"name": "eap:dev_dependency", "value": str(bool(entry.get("dev"))).lower()},
            ],
        })
        components[-1]["_license"] = _normalize_license(str(license_raw))
    return components


def _cyclonedx_licenses(license_id: str) -> list[dict]:
    """把归一后的许可证转换为 CycloneDX 结构：SPDX 标识用 id，描述性文本用 name。"""
    if license_id == "UNKNOWN":
        return []
    if license_id in PERMISSIVE | WEAK_COPYLEFT | FORBIDDEN:
        return [{"license": {"id": license_id}}]
    return [{"license": {"name": license_id}}]


def build_sbom(components: list[dict]) -> dict:
    import hashlib as _hash
    rendered = []
    for comp in components:
        item = {k: v for k, v in comp.items() if k != "_license"}
        licenses = _cyclonedx_licenses(comp.get("_license", "UNKNOWN"))
        if licenses:
            item["licenses"] = licenses
        rendered.append(item)
    spec = {
        "bomFormat": "CycloneDX",
        "specVersion": "1.5",
        "version": 1,
        "metadata": {
            "timestamp": datetime.now(timezone.utc).strftime("%Y-%m-%dT%H:%M:%SZ"),
            "tools": [{"vendor": "EAP", "name": "generate_sbom.py", "version": "1.0.0"}],
            "component": {
                "type": "application",
                "bom-ref": "eap-agent-platform@1.0.0",
                "name": "eap-agent-platform",
                "version": "1.0.0",
                "description": "企业级 Agent 管理平台（微服务 + 双引擎 + 统一运营管理）",
            },
        },
        "components": rendered,
    }
    # 序列号按内容哈希生成，保证同一份依赖清单重复生成结果稳定，便于 CI 比对漂移
    digest = _hash.sha256(json.dumps(
        [(c["bom-ref"]) for c in components], sort_keys=True).encode()).hexdigest()
    spec["serialNumber"] = f"urn:uuid:{uuid.uuid5(uuid.NAMESPACE_URL, digest)}"
    return spec


def write_ledger(components: list[dict]) -> Path:
    counter = Counter(c["_license"] for c in components)
    buckets: dict[str, list[dict]] = {}
    for comp in components:
        buckets.setdefault(_risk(comp["_license"]), []).append(comp)

    lines = [
        "# 依赖许可证台账",
        "",
        f"生成时间：{datetime.now(timezone.utc).strftime('%Y-%m-%d %H:%M UTC')}　"
        f"组件总数：{len(components)}",
        "",
        "由 `python backend/scripts/generate_sbom.py` 生成，依赖变更后需重新执行；"
        "物料清单见 [eap-sbom.json](file:///F:/pari/Project/agent%20managent/docs/sbom/eap-sbom.json)。",
        "",
        "## 1. 许可证分布",
        "",
        "| 许可证 | 组件数 |",
        "| --- | --- |",
    ]
    for license_id, count in counter.most_common():
        lines.append(f"| {license_id} | {count} |")

    lines += [
        "",
        "## 2. 风险分级",
        "",
        "| 分级 | 含义 | 处置要求 |",
        "| --- | --- | --- |",
        "| 宽松 | MIT/ISC/Apache-2.0/BSD 等 | 保留版权与许可声明即可分发 |",
        "| 弱互惠 | LGPL/MPL/EPL | 允许动态链接使用，修改库本身需开源，须保留声明 |",
        "| 禁止 | AGPL/SSPL | 未经法务评估不得引入；Grafana 已按此规则排除 |",
        "| 待确认 | 无许可证元数据 | 需人工核对上游仓库 LICENSE 文件 |",
        "",
    ]

    order = ["禁止", "待评估", "待确认", "弱互惠", "宽松"]
    for risk in order:
        items = buckets.get(risk)
        if not items:
            continue
        lines += [f"### {risk}（{len(items)}）", "", "| 组件 | 版本 | 许可证 |", "| --- | --- | --- |"]
        for comp in sorted(items, key=lambda c: c["name"]):
            lines.append(f"| {comp['name']} | {comp['version']} | {comp['_license']} |")
        lines.append("")

    if not buckets.get("禁止"):
        lines += ["**结论**：当前依赖清单中未发现 AGPL/SSPL 等禁止类许可证。", ""]

    unknown = buckets.get("待确认") or []
    if unknown:
        lines += [
            f"> 提示：{len(unknown)} 个组件缺少许可证元数据，"
            "多为未安装的 Python 包或 npm 可选平台包，需在发布前一并核对。",
            "",
        ]

    path = OUT_DIR / "licenses.md"
    path.write_text("\n".join(lines), encoding="utf-8")
    return path


def main() -> int:
    OUT_DIR.mkdir(parents=True, exist_ok=True)
    components = python_components() + npm_components()
    if not components:
        print("未找到任何依赖，检查 requirements.txt / package-lock.json")
        return 1

    sbom = build_sbom(components)
    ledger = write_ledger(components)
    sbom_path = OUT_DIR / "eap-sbom.json"
    sbom_path.write_text(json.dumps(sbom, ensure_ascii=False, indent=2), encoding="utf-8")
    risks = Counter(_risk(c["_license"]) for c in components)
    print(f"SBOM: {sbom_path.relative_to(ROOT)}  组件 {len(components)} 个")
    print(f"台账: {ledger.relative_to(ROOT)}")
    print("风险分布: " + "，".join(f"{k}={v}" for k, v in risks.most_common()))
    return 0


if __name__ == "__main__":
    sys.exit(main())
