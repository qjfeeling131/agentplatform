"""PostgreSQL 访问层：每服务独立数据库、启动自动建库建表、事务级租户上下文与 RLS。"""
import time
from contextlib import contextmanager
from pathlib import Path

import psycopg
from psycopg.rows import dict_row
from psycopg_pool import ConnectionPool

from . import config

BASE_DIR = Path(__file__).resolve().parent.parent


class Session:
    """一次数据库事务内的操作句柄。租户上下文由事务级 set_config 提供。"""

    def __init__(self, conn):
        self.conn = conn

    def execute(self, sql: str, params=None):
        cur = self.conn.cursor()
        cur.execute(sql, params)
        return cur

    def fetch_all(self, sql: str, params=None):
        with self.conn.cursor() as cur:
            cur.execute(sql, params)
            return cur.fetchall()

    def fetch_one(self, sql: str, params=None):
        with self.conn.cursor() as cur:
            cur.execute(sql, params)
            return cur.fetchone()

    def scalar(self, sql: str, params=None):
        row = self.fetch_one(sql, params)
        if not row:
            return None
        return next(iter(row.values()))

    def executemany(self, sql: str, rows):
        with self.conn.cursor() as cur:
            cur.executemany(sql, rows)
            return cur.rowcount


class PgDb:
    def __init__(self, service_name: str, sql_dir: str = None):
        self.service_name = service_name
        self.database = config.db_name(service_name)
        if not self.database or not all(ch.isalnum() or ch == "_" for ch in self.database):
            raise ValueError(f"非法数据库名：{self.database}")
        if sql_dir:
            self.sql_dir = Path(sql_dir)
        else:
            candidates = [
                BASE_DIR / "database" / service_name,
                BASE_DIR.parent / "database" / service_name,
            ]
            self.sql_dir = next((path for path in candidates if path.exists()), candidates[0])
        self._pool = None

    # -- 初始化 -------------------------------------------------------------
    def init(self):
        self._ensure_database()
        self._open_pool()
        self.migrate()

    def _ensure_database(self):
        attempts = max(1, int(config.env("EAP_DB_CONNECT_RETRIES", "60")))
        last_error = None
        for _ in range(attempts):
            try:
                with psycopg.connect(config.pg_conninfo(config.maintenance_db()), autocommit=True) as conn:
                    exists = conn.execute(
                        "SELECT 1 FROM pg_database WHERE datname = %s", (self.database,)
                    ).fetchone()
                    if not exists:
                        conn.execute(f'CREATE DATABASE "{self.database}"')
                return
            except psycopg.errors.DuplicateDatabase:
                return
            except psycopg.OperationalError as exc:
                last_error = exc
                time.sleep(1)
        raise RuntimeError(f"无法连接 PostgreSQL：{last_error}")

    def _open_pool(self):
        self._pool = ConnectionPool(
            config.pg_conninfo(self.database),
            min_size=1,
            max_size=int(config.env("EAP_PG_POOL_SIZE", "8")),
            timeout=30,
            kwargs={"row_factory": dict_row},
            open=True,
        )

    def migrate(self):
        if not self.sql_dir.exists():
            return
        with psycopg.connect(config.pg_conninfo(self.database), autocommit=True,
                             row_factory=dict_row) as conn:
            conn.execute(
                """CREATE TABLE IF NOT EXISTS schema_migrations (
                       version VARCHAR(255) PRIMARY KEY,
                       applied_at TIMESTAMPTZ NOT NULL DEFAULT NOW()
                   )"""
            )
            applied = {row["version"] for row in conn.execute("SELECT version FROM schema_migrations").fetchall()}
            for file in sorted(self.sql_dir.glob("*.sql")):
                if file.name in applied:
                    continue
                sql = file.read_text(encoding="utf-8")
                with conn.transaction():
                    conn.execute(sql)
                    conn.execute("INSERT INTO schema_migrations(version) VALUES (%s)", (file.name,))

    def close(self):
        if self._pool is not None:
            self._pool.close()

    # -- 会话 ---------------------------------------------------------------
    @contextmanager
    def session(self, tenant_id: str = None, system: bool = False):
        if self._pool is None:
            raise RuntimeError("数据库尚未初始化")
        with self._pool.connection() as conn:
            try:
                if system:
                    conn.execute("SELECT set_config('app.bypass_rls', 'on', true)")
                if tenant_id:
                    conn.execute("SELECT set_config('app.tenant_id', %s, true)", (str(tenant_id),))
                yield Session(conn)
                conn.commit()
            except Exception:
                conn.rollback()
                raise

    def ping(self):
        with self.session(system=True) as s:
            s.execute("SELECT 1")
        return True
