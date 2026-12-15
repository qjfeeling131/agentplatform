"""EAP 平台性能基线压测：并发创建执行并轮询至终态，输出 P50/P95/P99 与成功率。

示例：
    python tests/performance/load_test.py --base-url http://127.0.0.1:3000 \
        --concurrency 20 --requests 200 --p95-ms 2000 --error-rate 0.05

退出码：0 达标；1 未达标（错误率超阈值或 P95 超阈值）；2 压测准备失败。
"""
import argparse
import asyncio
import json
import sys
import time
from pathlib import Path

import httpx

ROOT = Path(__file__).resolve().parents[2]
sys.path.insert(0, str(ROOT / "shared" / "sdk" / "python"))

from eap_sdk import EapClient  # noqa: E402

TERMINAL = {"SUCCEEDED", "FAILED", "CANCELLED"}


def percentile(values, ratio: float) -> float:
    if not values:
        return 0.0
    ordered = sorted(values)
    index = min(len(ordered) - 1, int(round((len(ordered) - 1) * ratio)))
    return ordered[index]


def pick_agent(base_url: str, username: str, password: str) -> str:
    with EapClient(base_url=base_url) as client:
        client.login(username, password)
        published = client.published_agents()
        if not published:
            raise RuntimeError("没有已发布 Agent，请先发布一个 Agent 再压测")
        return published[0]["agent_id"]


async def one_execution(client: httpx.AsyncClient, agent_id: str, sem: asyncio.Semaphore,
                        result: dict):
    async with sem:
        started = time.perf_counter()
        try:
            response = await client.post("/api/v1/agent-execution/executions",
                                         json={"agent_id": agent_id,
                                               "input": {"message": "压测请求：请返回订单状态"}})
            created = time.perf_counter() - started
            result["create_latency"].append(created)
            body = response.json()
            if response.status_code >= 400:
                result["errors"] += 1
                result["error_codes"][body.get("code", str(response.status_code))] = \
                    result["error_codes"].get(body.get("code", str(response.status_code)), 0) + 1
                return
            execution_id = body["data"]["execution_id"]
            deadline = time.perf_counter() + 180
            status = "UNKNOWN"
            while time.perf_counter() < deadline:
                detail = await client.get(f"/api/v1/agent-execution/executions/{execution_id}")
                payload = detail.json()
                if detail.status_code >= 400:
                    break
                status = payload["data"]["status"]
                if status in TERMINAL:
                    break
                await asyncio.sleep(0.2)
            result["total_latency"].append(time.perf_counter() - started)
            result["statuses"][status] = result["statuses"].get(status, 0) + 1
            if status != "SUCCEEDED":
                result["errors"] += 1
        except Exception as exc:  # 网络异常计入错误率
            result["errors"] += 1
            result["exceptions"].append(repr(exc))


async def run(args) -> dict:
    login = httpx.post(f"{args.base_url}/api/v1/iam/token",
                       json={"username": args.username, "password": args.password}, timeout=30)
    if login.status_code != 200:
        raise RuntimeError(f"登录失败：{login.status_code} {login.text[:200]}")
    token = login.json()["data"]["access_token"]
    agent_id = args.agent_id or pick_agent(args.base_url, args.username, args.password)

    result = {"create_latency": [], "total_latency": [], "errors": 0, "statuses": {},
              "error_codes": {}, "exceptions": []}
    sem = asyncio.Semaphore(args.concurrency)
    limits = httpx.Limits(max_connections=args.concurrency * 2,
                          max_keepalive_connections=args.concurrency)
    async with httpx.AsyncClient(base_url=args.base_url, timeout=args.timeout, limits=limits,
                                 headers={"Authorization": f"Bearer {token}"}) as client:
        started = time.perf_counter()
        await asyncio.gather(*[
            one_execution(client, agent_id, sem, result) for _ in range(args.requests)
        ])
        result["duration"] = time.perf_counter() - started
    result["agent_id"] = agent_id
    return result


def summarize(result: dict, args) -> dict:
    total = args.requests
    error_rate = result["errors"] / total if total else 1.0
    create = result["create_latency"]
    total_latency = result["total_latency"]
    summary = {
        "agent_id": result["agent_id"],
        "requests": total,
        "concurrency": args.concurrency,
        "duration_s": round(result["duration"], 3),
        "qps": round(total / result["duration"], 2) if result["duration"] else 0,
        "error_rate": round(error_rate, 4),
        "create_ms": {k: round(v * 1000, 1) for k, v in {
            "p50": percentile(create, 0.50), "p95": percentile(create, 0.95),
            "p99": percentile(create, 0.99)}.items()},
        "e2e_ms": {k: round(v * 1000, 1) for k, v in {
            "p50": percentile(total_latency, 0.50), "p95": percentile(total_latency, 0.95),
            "p99": percentile(total_latency, 0.99)}.items()},
        "statuses": result["statuses"],
        "error_codes": result["error_codes"],
        "exceptions": result["exceptions"][:5],
    }
    failures = []
    if summary["e2e_ms"]["p95"] > args.p95_ms:
        failures.append(f"P95 {summary['e2e_ms']['p95']}ms > 阈值 {args.p95_ms}ms")
    if error_rate > args.error_rate:
        failures.append(f"错误率 {error_rate:.2%} > 阈值 {args.error_rate:.0%}")
    summary["thresholds"] = {"p95_ms": args.p95_ms, "error_rate": args.error_rate}
    summary["result"] = "PASS" if not failures else "FAIL"
    summary["failures"] = failures
    return summary


def main() -> int:
    parser = argparse.ArgumentParser(description="EAP 平台性能基线压测")
    parser.add_argument("--base-url", default="http://127.0.0.1:3000")
    parser.add_argument("--username", default="admin")
    parser.add_argument("--password", default="eap123456")
    parser.add_argument("--agent-id", default="")
    parser.add_argument("--requests", type=int, default=50)
    parser.add_argument("--concurrency", type=int, default=10)
    parser.add_argument("--timeout", type=float, default=60.0)
    parser.add_argument("--p95-ms", type=float, default=5000.0)
    parser.add_argument("--error-rate", type=float, default=0.05)
    parser.add_argument("--json", default="", help="将汇总结果写入指定 JSON 文件")
    args = parser.parse_args()
    try:
        result = asyncio.run(run(args))
    except Exception as exc:
        print(f"[perf] 准备失败：{exc}", file=sys.stderr)
        return 2
    summary = summarize(result, args)
    print(json.dumps(summary, ensure_ascii=False, indent=2))
    if args.json:
        Path(args.json).write_text(json.dumps(summary, ensure_ascii=False, indent=2), encoding="utf-8")
    return 0 if summary["result"] == "PASS" else 1


if __name__ == "__main__":
    raise SystemExit(main())
