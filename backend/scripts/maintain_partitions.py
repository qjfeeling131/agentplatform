"""agent_event 分区维护：预建未来月份分区，按保留期归档/删除历史分区。

用法：
    python scripts/maintain_partitions.py                     # 预建未来 2 个月，仅检查过期分区
    python scripts/maintain_partitions.py --ahead 3 --retention 6
    python scripts/maintain_partitions.py --retention 6 --drop-old

说明：
- 只操作 agentops 库的 agent_event 表；默认 dry-run（不删除任何数据）。
- 新分区自动继承父表索引；分区命名 agent_event_YYYYMM（兼容 YYYY_MM）。
- 过期分区先 DETACH 再可选择 DROP，避免一次性锁表。
"""
import argparse
import datetime
import sys
from pathlib import Path

BACKEND = Path(__file__).resolve().parents[1]
sys.path.insert(0, str(BACKEND))

import psycopg  # noqa: E402

from eap_platform import config  # noqa: E402

PARTITION_PREFIX = "agent_event_"


def month_start(year: int, month: int) -> datetime.date:
    return datetime.date(year, month, 1)


def partition_name(year: int, month: int) -> str:
    return f"{PARTITION_PREFIX}{year}{month:02d}"


def parse_partition(name: str):
    """兼容 agent_event_YYYYMM 与 agent_event_YYYY_MM 两种命名。"""
    suffix = name[len(PARTITION_PREFIX):]
    try:
        if "_" in suffix:
            year, month = (int(part) for part in suffix.split("_"))
        elif len(suffix) == 6 and suffix.isdigit():
            year, month = int(suffix[:4]), int(suffix[4:])
        else:
            return None
    except ValueError:
        return None
    if not (1 <= month <= 12):
        return None
    return year, month


def shift_month(year: int, month: int, delta: int):
    index = year * 12 + (month - 1) + delta
    return index // 12, index % 12 + 1


def desired_partitions(ahead: int, today: datetime.date):
    for offset in range(0, ahead + 1):
        yield shift_month(today.year, today.month, offset)


def existing_partitions(conn):
    with conn.cursor() as cur:
        cur.execute(
            "SELECT relname FROM pg_class WHERE relname LIKE %s AND relkind = 'r'",
            (PARTITION_PREFIX + "%",),
        )
        return {row[0] for row in cur.fetchall()}


def main() -> int:
    parser = argparse.ArgumentParser(description="agent_event 分区维护")
    parser.add_argument("--ahead", type=int, default=2, help="预建未来月份数（含当月）")
    parser.add_argument("--retention", type=int, default=6, help="保留月数，早于该范围视为过期")
    parser.add_argument("--drop-old", action="store_true", help="真正删除过期分区（默认仅列出）")
    parser.add_argument("--database", default=config.db_name("agentops"))
    args = parser.parse_args()

    today = datetime.date.today()
    conninfo = config.pg_conninfo(args.database)
    with psycopg.connect(conninfo, autocommit=True) as conn:
        existing = existing_partitions(conn)
        for year, month in desired_partitions(args.ahead, today):
            name = partition_name(year, month)
            if name in existing:
                continue
            start = month_start(year, month)
            ny, nm = shift_month(year, month, 1)
            end = month_start(ny, nm)
            ddl = (f'CREATE TABLE IF NOT EXISTS "{name}" PARTITION OF agent_event '
                   f"FOR VALUES FROM ('{start}') TO ('{end}')")
            conn.execute(ddl)
            print(f"[partition] created {name} [{start} ~ {end})")

        cutoff = month_start(*shift_month(today.year, today.month, -args.retention))
        with conn.cursor() as cur:
            cur.execute(
                "SELECT relname FROM pg_class WHERE relname LIKE %s AND relkind = 'r' ORDER BY relname",
                (PARTITION_PREFIX + "%",),
            )
            names = [row[0] for row in cur.fetchall()]
        for name in names:
            if name.endswith("_default"):
                continue
            parsed = parse_partition(name)
            if parsed is None:
                continue
            year, month = parsed
            if month_start(year, month) >= cutoff:
                continue
            if not args.drop_old:
                print(f"[partition] expired {name}（加 --drop-old 执行删除）")
                continue
            conn.execute(f'ALTER TABLE agent_event DETACH PARTITION "{name}"')
            conn.execute(f'DROP TABLE IF EXISTS "{name}"')
            print(f"[partition] dropped {name}")

    print(f"[partition] done database={args.database} ahead={args.ahead} retention={args.retention}")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
