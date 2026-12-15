# EAP Agent 管理平台 · 总体架构

微服务 + 双引擎 + 统一运营管理。控制面与运行面分离，公共能力独立成服务，租户隔离从 API 贯穿到数据库。

## 1. 逻辑分层

```
接入层      Web Console(admin/agentops) | OpenAPI | Python SDK | 业务系统
             │
API Gateway  :3000  路由 / 认证透传 / 限流 / 统一 OpenAPI / Prometheus 指标
             │
控制面       IAM User Tenant File Notification Audit
             Agent Registry / Lifecycle / Release Manager / AgentOps
             │
运行面       AEP(agent-execution) → Runtime Adapter → DSH / LangGraph
             Model / Tool / MCP / Skill / RAG
             │
可观测性     Prometheus 指标 + 结构化日志 + trace_id + Outbox 事件
```

## 2. 服务清单

| 服务 | 端口 | 数据库 | 职责 |
| --- | --- | --- | --- |
| gateway | 3000 | - | 统一入口、SSE 透传、限流、契约聚合 |
| iam | 5201 | agent_iam_db | 登录、Token/刷新、注销、会话 |
| user | 5202 | agent_user_db | 用户档案、状态、成员关系 |
| tenant | 5203 | agent_tenant_db | 租户、成员、组织、配置、配额 |
| file | 5204 | agent_file_db | 上传授权、元数据、下载 |
| notification | 5205 | agent_notification_db | 站内通知、模板、投递记录 |
| audit | 5206 | agent_audit_db | 操作/安全审计（追加写） |
| agent-registry | 5211 | agent_registry_db | Agent 定义、版本、模型/Skill/插件/知识库 |
| agent-lifecycle | 5212 | agent_lifecycle_db | 提交、审批、发布、下线、时间线 |
| agent-execution (AEP) | 5213 | agent_execution_db | 统一执行、引擎路由、SSE、执行事件 |
| agentops | 5214 | agent_ops_db | 执行监控、用量成本、告警、Trace 查询 |
| release-manager | 5215 | agent_release_db | 发布记录、灰度规则、流量路由、回滚 |
| dsh-adapter | 5221 | - | DSH Runtime 适配（统一 Runtime 协议） |
| langgraph-adapter | 5222 | - | LangGraph Runtime 适配 |

## 3. 数据所有权

- 每个服务独占数据库，禁止跨库 SQL；跨服务数据只通过 API / Outbox 事件 / 本地只读投影获取。
- 共享库 + `tenant_id` + PostgreSQL RLS（`FORCE ROW LEVEL SECURITY`）作为第二道防线。
- 应用账号 `eap` 为 `NOSUPERUSER + CREATEDB`，不具备表 Owner / BYPASSRLS 权限。
- 租户 ID 只来自 JWT（服务端可信上下文）；客户端 `x-tenant-id` 与 Token 不一致直接拒绝（`TENANT_003`）。

## 4. 双引擎与灰度

- 平台标准 Agent Definition 与引擎解耦，引擎专属参数放 `engine_config`，由 Adapter 转换。
- 统一 Runtime 协议：`createExecution / startExecution / getExecution / cancelExecution / streamExecution / getExecutionResult / healthCheck`。
- 统一执行状态：`PENDING → QUEUED → RUNNING → SUCCEEDED|FAILED|CANCELLED`（含 `WAITING_INPUT`、`RETRYING`）。
- 路由优先级：用户规则 → 租户规则 → Agent 版本规则 → 百分比（稳定哈希）→ 默认引擎；规则持久化在 `agent_release_rule`。
- 引擎故障时不自动切换非幂等任务；执行中任务留在原引擎直至终态。

## 5. 事件与一致性

- 业务写与 `event_outbox` 同事务提交，Worker 批量投递 audit / agentops，指数退避重试，超过上限进入 `DEAD`。
- `agent_event` 按时间 RANGE 分区，高频事件与执行主表分离，支持采样与保留策略。

## 6. 关键决策（已落地）

| 决策 | 结果 |
| --- | --- |
| 数据库 | PostgreSQL 16 + FORCE RLS（MySQL 方案作废） |
| 身份 | 自研 IAM 门面（JWT HS256 + Refresh 轮换 + 会话表） |
| 消息 | 首期不引入 Kafka，使用 Transactional Outbox |
| 灰度规则 | 独立 `agent_release_rule` 表，支持按优先级命中 |
| 可观测性 | 每服务 `/metrics` + 网关聚合，Prometheus 抓取与告警规则 |
| 看板选型 | 不引入 Grafana：AgentOps 控制台 + Prometheus API 自研看板，规避 AGPLv3 风险 |
| 契约 | OpenAPI 3.1 由应用自动导出，网关 `/openapi.json` 聚合 |

## 7. 相关文档

- 数据库与 RLS：[database.md](file:///F:/pari/Project/agent%20managent/docs/database.md)
- 安全模型：[security.md](file:///F:/pari/Project/agent%20managent/docs/security.md)
- 部署与运维：[deployment.md](file:///F:/pari/Project/agent%20managent/docs/deployment.md)
- 测试与 CI：[testing.md](file:///F:/pari/Project/agent%20managent/docs/testing.md)
- 运维手册：[runbook.md](file:///F:/pari/Project/agent%20managent/docs/runbook.md)
- 验收报告：[acceptance-report.md](file:///F:/pari/Project/agent%20managent/docs/acceptance-report.md)
