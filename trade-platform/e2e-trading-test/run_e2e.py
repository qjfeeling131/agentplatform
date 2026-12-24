# -*- coding: utf-8 -*-
"""
交易平台端到端验收套件 —— 主编排器（对齐 PRD/e2e.md 第 8/24 章）。

职责：
  1. 加载 config/test-env.json，登录 admin / app_a / app_b；
  2. 按固定依赖顺序执行八个自动化分组（platform/product/order/inventory/
     payment/cancel/refund/isolation/event）；
  3. 将 catalog 中未被场景记录的条目按其真实 default 播种为
     GAP/BLOCKED/MANUAL；default=PASS 却无场景记录的，直接判 FAIL（禁止冒充通过）；
  4. 执行跨服务 SQL 一致性核对；
  5. 输出 reports/e2e-report-<run_id>.md|json 与 latest 副本；
  6. 退出码：存在 FAIL 用例 -> 1；环境致命（admin 无法登录）-> 2；其余 -> 0。

用法：
  python run_e2e.py                         # 全量（含约 2 分钟 DLQ 与故障演练，8~15 分钟）
  python run_e2e.py --no-chaos              # 跳过 MQ 停服/容器重启演练（相关用例 BLOCKED）
  python run_e2e.py --group order,payment   # 只跑指定分组
  python run_e2e.py --list-groups
"""
from __future__ import annotations

import argparse
import copy
import importlib
import sys
import time
import traceback
import uuid
from typing import Any, Callable

from e2e_lib import (
    load_config, Ctx, Recorder, write_reports,
    PASS, FAIL, GAP, BLOCKED, MANUAL,
)
from e2e_catalog import CATALOG, CHAINS
from consistency_checks import run_consistency

# 固定执行顺序：基础平台/商品 -> 订单 -> 库存映射 -> 支付 -> 取消 -> 退款 -> 隔离 -> 事件故障（最慢）
GROUP_ORDER = [
    "platform", "product", "order", "inventory", "payment",
    "cancel", "refund", "isolation", "event",
]
# mini（小程序/微信）没有可在本环境运行的函数，其 catalog 条目全部走 default 播种
SELECTABLE_GROUPS = GROUP_ORDER + ["mini"]

GROUP_FUNCS: dict[str, tuple[str, str]] = {
    "platform": ("scenarios_platform_product", "run_platform"),
    "product": ("scenarios_platform_product", "run_product"),
    "order": ("scenarios_order", "run_order"),
    "inventory": ("scenarios_order", "run_inventory"),
    "payment": ("scenarios_payment", "run_payment"),
    "cancel": ("scenarios_cancel", "run_cancel"),
    "refund": ("scenarios_refund", "run_refund"),
    "isolation": ("scenarios_isolation", "run_isolation"),
    "event": ("scenarios_event", "run_event"),
}

# 六条主链路 -> 追溯用例（仅用于把本轮真实结果汇总进链路结论，不改变人工固化的 BLOCKED/PARTIAL 语义）
CHAIN_CASES: dict[int, list[str]] = {
    1: ["P-003", "P-005", "CAN-001",
        "INV-001", "INV-002", "INV-003", "INV-004", "INV-005",
        "INV-006", "INV-008", "INV-009", "INV-010"],
    2: ["P-001", "P-002", "P-004", "P-012", "PAY-001"],
    3: ["CAN-001", "CAN-002", "CAN-003", "INV-003"],
    4: ["REF-001", "REF-002", "REF-003", "REF-004", "REF-007",
        "REF-009", "REF-011"],
    5: ["CAN-005", "CAN-007", "EVT-001", "EVT-002", "EVT-003",
        "EVT-004", "EVT-005", "EVT-006", "EVT-008", "EVT-009",
        "EVT-010", "EVT-012"],
    6: ["PAY-003", "PAY-004", "PAY-015", "P-010", "P-011",
        "CAN-008", "REF-010", "REF-012"],
}

# 这些 catalog 分组没有自动化函数，其 default 即最终结论
NON_AUTOMATED_GROUPS = {"mini"}


def parse_groups(raw: str) -> list[str]:
    if not raw or raw.strip().lower() in ("all", "*"):
        # mini 无自动化函数，但纳入默认集合，使其 catalog 条目以“已评估/缺口播种”口径入报告
        return list(GROUP_ORDER) + ["mini"]
    wanted = [g.strip().lower() for g in raw.split(",") if g.strip()]
    unknown = [g for g in wanted if g not in SELECTABLE_GROUPS]
    if unknown:
        raise SystemExit(f"未知分组: {unknown}；可选: {SELECTABLE_GROUPS}")
    # 按依赖拓扑排序，忽略用户传入顺序中的重复
    selected = [g for g in GROUP_ORDER if g in wanted]
    for g in wanted:
        if g == "mini" and g not in selected:
            selected.append("mini")
    return selected


def seed_catalog_defaults(rec: Recorder, executed_groups: set[str]) -> None:
    """
    为没有被任何场景函数记录的 catalog 条目补终态。
    原则：缺口/阻塞/人工条目如实播种；PASS 条目缺失属于套件实现事故，判 FAIL。
    """
    for meta in CATALOG:
        cid = meta["id"]
        if cid in rec.results:
            continue
        group = meta.get("group", "")
        default = meta.get("default", MANUAL)
        note = meta.get("gap_note") or meta.get("expected", "")
        cr = rec.case(cid)
        if group not in executed_groups:
            # 本轮 --group 未覆盖（或 mini 等无函数分组）
            if default in (BLOCKED, MANUAL, GAP):
                cr.finish(default, f"本轮未执行分组 '{group}'；目录预设结论：{note}")
            else:
                cr.finish(MANUAL, f"本轮未选择执行分组 '{group}'（目录默认 {default}，需全量运行验证）")
            continue
        if default in (BLOCKED, MANUAL, GAP):
            cr.finish(default, note)
        else:
            cr.finish(FAIL, "套件实现遗漏：catalog 标记 default=PASS，但所选分组执行后没有任何场景记录该用例；"
                            "禁止以种子 PASS 冒充自动化覆盖")


def derive_chains(rec: Recorder) -> list[dict[str, Any]]:
    chains = copy.deepcopy(CHAINS)
    for ch in chains:
        ids = CHAIN_CASES.get(ch["no"], [])
        touched = [cid for cid in ids if cid in rec.results]
        counts = {PASS: 0, FAIL: 0, GAP: 0, BLOCKED: 0, MANUAL: 0}
        failed_ids: list[str] = []
        for cid in touched:
            st = rec.results[cid].status or MANUAL
            counts[st] = counts.get(st, 0) + 1
            if st == FAIL:
                failed_ids.append(cid)
        suffix = (
            f" 本轮自动化覆盖 {len(touched)}/{len(ids)} 项："
            f"PASS {counts[PASS]}、FAIL {counts[FAIL]}、GAP {counts[GAP]}、"
            f"BLOCKED {counts[BLOCKED]}、MANUAL {counts[MANUAL]}。"
        )
        if failed_ids:
            suffix += " FAIL 用例：" + ",".join(failed_ids) + "（链路结论降级为 FAIL）。"
            ch["status"] = FAIL
        ch["evidence"] = str(ch.get("evidence", "")) + suffix
    return chains


def run_group(group: str, ctx: Ctx, rec: Recorder, cfg: dict[str, Any]) -> None:
    if group in NON_AUTOMATED_GROUPS or group not in GROUP_FUNCS:
        print(f"[group] {group}: 无自动化函数，catalog 条目将按 default 播种")
        return
    module_name, func_name = GROUP_FUNCS[group]
    print(f"\n[group] ===== {group} -> {module_name}.{func_name} =====", flush=True)
    started = time.time()
    try:
        module = importlib.import_module(module_name)
        func: Callable[[Ctx, Recorder, dict[str, Any]], None] = getattr(module, func_name)
        func(ctx, rec, cfg)
        print(f"[group] {group} done in {time.time() - started:.1f}s", flush=True)
    except Exception:  # noqa: BLE001 分组级兜底：记录但不中断后续分组
        tb = traceback.format_exc()
        print(f"[group] {group} RAISED:\n{tb}", flush=True)
        cr = rec.case(f"GROUP-{group}")
        cr.add_evidence(traceback=tb[-3000:])
        cr.finish(FAIL, f"分组执行抛出未捕获异常：{tb.strip().splitlines()[-1][:300]}")


def main(argv: list[str] | None = None) -> int:
    parser = argparse.ArgumentParser(description="交易平台 e2e.md 端到端验收套件")
    parser.add_argument("--group", default="", help="逗号分隔：" + ",".join(SELECTABLE_GROUPS))
    parser.add_argument("--no-chaos", action="store_true",
                        help="关闭 MQ 停服与容器重启故障注入（EVT-002~006 将记 BLOCKED）")
    parser.add_argument("--list-groups", action="store_true")
    args = parser.parse_args(argv)

    if args.list_groups:
        print("可选分组（执行顺序固定）：")
        for g in GROUP_ORDER:
            print(f"  {g:<12} {GROUP_FUNCS[g][0]}.{GROUP_FUNCS[g][1]}")
        print(f"  {'mini':<12} 无自动化（微信小程序/真实微信渠道，catalog 播种 MANUAL/BLOCKED）")
        return 0

    selected = parse_groups(args.group)

    cfg = load_config()
    if args.no_chaos:
        cfg.setdefault("chaos", {})["enable_mq_outage"] = False
        cfg["chaos"]["enable_service_restart"] = False

    run_id = time.strftime("E2E%Y%m%d%H%M%S") + "-" + uuid.uuid4().hex[:6]
    ctx = Ctx(cfg, run_id)
    rec = Recorder(run_id)

    print("=" * 78)
    print(f"交易平台 e2e 验收  run_id={run_id}")
    print(f"env={cfg['env_name']} gateway={cfg['gateway']} groups={selected}")
    print(f"chaos={cfg.get('chaos', {})}")
    print("=" * 78, flush=True)

    # ---- 身份登录：admin 是致命前置；app_a/app_b 仅隔离组需要，失败不终止 ----
    login_info: dict[str, Any] = {}
    ok, detail = ctx.login("admin")
    login_info["admin"] = {"ok": ok, "detail": detail}
    print(f"[login] admin: ok={ok} {detail}", flush=True)
    if not ok:
        print("[FATAL] admin 登录失败，网关/认证服务可能未就绪；未生成验收报告，请先 `docker compose ps` 检查全栈。",
              file=sys.stderr, flush=True)
        return 2
    for ident in ("app_a", "app_b"):
        ok2, detail2 = ctx.login(ident)
        login_info[ident] = {"ok": ok2, "detail": detail2}
        print(f"[login] {ident}: ok={ok2} {detail2}", flush=True)

    # ---- 按拓扑顺序执行分组 ----
    executed: set[str] = set()
    for g in selected:
        run_group(g, ctx, rec, cfg)
        executed.add(g)

    # ---- 播种未记录的 catalog 条目 ----
    seed_catalog_defaults(rec, executed)

    # ---- 跨服务一致性核对（任何异常内部已转 ERROR 项，这里再兜底） ----
    print("\n[consistency] 执行 PostgreSQL 只读一致性核对 ...", flush=True)
    try:
        consistency = run_consistency(ctx, cfg)
    except Exception:  # noqa: BLE001
        consistency = [{
            "name": "一致性核对编排异常", "db": "-", "ok": False,
            "result": "ERROR", "detail": traceback.format_exc()[-1000:],
        }]
    for item in consistency:
        print(f"  [{item['result']:<7}] {item['name']} :: {item['detail'][:160]}", flush=True)

    # ---- 汇总链路 / 收尾 / 写报告 ----
    chains = derive_chains(rec)
    rec.finalize()
    counts = rec.counts()

    run_meta = {
        "groups_requested": selected,
        "groups_executed": sorted(executed),
        "no_chaos": bool(args.no_chaos),
        "chaos_config": cfg.get("chaos", {}),
        "logins": login_info,
        "python": sys.version.split()[0],
        "docker_available": ctx.db.docker_available(),
        "argv": sys.argv,
    }
    md_path, json_path = write_reports(cfg, rec, CATALOG, consistency, chains, run_meta)

    # ---- 控制台逐条结论 ----
    print("\n" + "=" * 78)
    print("用例结果（按记录顺序）：")
    for cid in rec.order:
        r = rec.results[cid]
        print(f"  [{(r.status or '?'):<7}] {cid:<10} {r.summary[:110]}")
    print("-" * 78)
    print(f"合计 {counts['TOTAL']}：PASS={counts[PASS]} FAIL={counts[FAIL]} "
          f"GAP={counts[GAP]} BLOCKED={counts[BLOCKED]} MANUAL={counts[MANUAL]}")
    print(f"Markdown: {md_path}")
    print(f"JSON    : {json_path}")
    print(f"Latest  : {md_path.parent / 'e2e-report-latest.md'}")
    print("=" * 78, flush=True)

    return 1 if counts[FAIL] > 0 else 0


if __name__ == "__main__":
    try:
        sys.exit(main())
    except SystemExit:
        raise
    except KeyboardInterrupt:
        print("\n[INTERRUPTED] 用户中断；注意检查 docker 故障演练容器是否已恢复（rabbitmq/order/payment）。",
              file=sys.stderr)
        sys.exit(130)
