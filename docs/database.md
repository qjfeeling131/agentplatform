# 数据库设计与多租户隔离

PostgreSQL 16。每个服务独占数据库，服务启动时自动建库、执行 `database/<service>/*.sql`，并通过 `schema_migrations` 记录已应用版本。

## 1. 数据库清单

| 数据库 | 主要表 |
| --- | --- |
| agent_iam_db | iam_application、iam_identity、iam_credential、platform_session、event_outbox |
| agent_user_db | sys_user、event_outbox |
| agent_tenant_db | sys_tenant、sys_organization、sys_tenant_member、sys_tenant_config、sys_tenant_policy、sys_tenant_quota、event_outbox |
| agent_file_db | file_object、file_access_log、event_outbox |
| agent_notification_db | notification_template、notification_message、notification_delivery、event_outbox |
| agent_audit_db | audit_event、login_audit、event_outbox |
| agent_registry_db | agent_definition、agent_version、model_registry、skill_registry、plugin_registry、knowledge_base、event_outbox |
| agent_lifecycle_db | published_agent、lifecycle_event、event_outbox |
| agent_execution_db | execution_task、execution_event、event_outbox |
| agent_ops_db | agent_execution、agent_usage_record、agent_event、event_outbox |
| agent_release_db | agent_release、agent_release_rule、event_outbox |

完整 DDL 见仓库根 `database/` 目录。

## 2. 关键设计

### 2.1 Agent 版本

- `agent_version` 保存平台标准配置 `agent_config` 与引擎专属 `engine_config`，并带 `engine_config_schema_version` / `platform_config_schema_version`（默认 `v1`）。
- 已发布版本不可原地修改，新配置必须创建新版本，保证回滚语义。

### 2.2 灰度规则

- `agent_release_rule`：`rule_type` 支持 TENANT / USER / PERCENTAGE / VERSION / DEFAULT，`priority` 决定命中顺序。
- 规则与发布记录分离，修改规则不改变历史发布记录含义。

### 2.3 高频事件

- `agent_event` 使用 `PARTITION BY RANGE (created_at)`，默认分区 `agent_event_default`，主键 `(id, created_at)`。
- 索引仅保留 `(execution_id, created_at)` 与 `(tenant_id, event_type, created_at DESC)`。
- 生产建议：按月预建分区、限制 `payload` 大小、按保留期 `DETACH/DROP` 历史分区。
- `agent_usage_record` 独立承载 Token 与成本，避免指标查询扫描事件表。

### 2.4 审计

- `audit_event` / `login_audit` 追加写；触发器禁止普通业务账号 UPDATE/DELETE 历史记录。
- 核心字段：`tenant_id、user_id、app_id、action、resource_type、resource_id、result、ip、trace_id、created_at`。

### 2.5 Outbox

- 所有服务持有 `event_outbox`，与业务数据同事务写入。
- Worker 以 `FOR UPDATE SKIP LOCKED` 批量取事件，指数退避重试（上限 300s），超过 10 次进入 `DEAD`。
- 事件投递到 audit（`audit.*`）与 agentops（其余），消费端以 `event_id` 幂等。

## 3. RLS 与连接池安全

```sql
ALTER TABLE agent_definition ENABLE ROW LEVEL SECURITY;
ALTER TABLE agent_definition FORCE ROW LEVEL SECURITY;  -- 表 Owner 也受约束
CREATE POLICY tenant_isolation_policy ON agent_definition
  USING (tenant_id = current_setting('app.tenant_id', true)::uuid)
  WITH CHECK (tenant_id = current_setting('app.tenant_id', true)::uuid);
```

应用侧实现（`backend/eap_platform/db.py`）：

1. 每个请求的数据库事务开始时执行 `SELECT set_config('app.tenant_id', %s, true)`，事务级生效。
2. 事务结束（commit/rollback）后上下文自动失效，不依赖连接级 `SET`，连接复用不串租户。
3. 无租户上下文的查询默认拒绝；后台/跨租户任务显式使用 `system=True`（`app.bypass_rls=on`）并记录审计。
4. 应用账号 `eap` 必须为 `NOSUPERUSER + CREATEDB`，不能是表 Owner，不能拥有 BYPASSRLS。
5. 事务异常回滚后不残留租户上下文（已由集成测试覆盖：同一连接连续处理两个租户）。

## 4. 迁移、备份与恢复

- 迁移：`database/<service>/NNN_*.sql` 按文件名顺序执行，一次一个事务；新增变更使用递增编号，禁止修改已应用脚本。
- 分区维护：`backend/scripts/maintain_partitions.py --ahead 2 --retention 6` 预建未来分区并列出过期分区；确认后加 `--drop-old` 执行删除。
- 备份：每日 `pg_dump -Fc` 全量 + WAL 归档；恢复演练按季度执行并记录 RTO/RPO。
- 回滚：DDL 变更提供对应 `NNN_rollback.sql`（大表变更先在影子表验证）。
- 性能：`agent_event` 写入压测、`agent_execution` 按租户时间索引查询验证；详见 `docs/testing.md`。

## 5. 禁止事项

- 禁止跨库 JOIN / 跨库外键；跨服务引用只存 ID。
- 禁止在未设置租户上下文的事务中读取业务表。
- 禁止使用超级用户作为应用账号（会绕过 RLS）。
