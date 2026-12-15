# 运维手册（Runbook）

适用于 V1.0 单集群部署：Docker Compose 联调环境与 Kubernetes 生产环境。

## 1. 环境与入口

| 组件 | Compose | Kubernetes |
| --- | --- | --- |
| API 网关 | http://localhost:3000 | `kubectl -n eap port-forward svc/gateway 3000:3000` |
| 管理控制台 | http://localhost:8080 | `kubectl -n eap port-forward svc/admin-console 8080:80` |
| 运营控制台 | http://localhost:8081 | `kubectl -n eap port-forward svc/agentops-console 8081:80` |
| Prometheus | http://localhost:9091 | `kubectl -n eap port-forward svc/prometheus 9090:9090` |
| PostgreSQL | localhost:5433（eap/eap123456） | 托管实例或 `eap` 命名空间内 StatefulSet |

演示账号：`admin / pm / dev / qa / release / user / auditor`，密码 `eap123456`（上线前必须修改或禁用）。

## 2. 日常巡检（每班一次）

```bash
kubectl -n eap get pods                 # 全部 Running，重启次数不增长
kubectl -n eap get deploy               # READY 全部等于期望副本
kubectl -n eap get pvc                  # Bound
curl -s localhost:3000/health
curl -s localhost:3000/metrics | head
curl -s localhost:9091/api/v1/targets | jq '.data.activeTargets[].health' | sort | uniq -c
curl -s localhost:9091/api/v1/rules | jq '.data.groups[].rules[].name'
```

关注：网关 5xx 比例、P95 延迟、Outbox 失败、429 数量、Postgres 连接数与磁盘使用。

## 3. 发布与回滚

```bash
# 构建与推送
docker build -f backend/Dockerfile -t registry/eap-backend:<tag> .
docker push registry/eap-backend:<tag>

# 滚动更新（单个服务）
kubectl -n eap set image deploy/agent-execution agent-execution=registry/eap-backend:<tag>
kubectl -n eap rollout status deploy/agent-execution --timeout=180s

# 快速回滚
kubectl -n eap rollout undo deploy/agent-execution
```

Agent 灰度发布通过 Release Manager 完成（`/api/v1/release-manager/rules` 与 `/agents/{id}/publish`），先按租户/用户/百分比小流量验证，再提升到 100%；异常时回滚发布记录并保留执行中任务在原引擎结束。

## 4. 告警响应

| 告警 | 判定 | 处理 |
| --- | --- | --- |
| EapServiceDown | 抓取目标 2 分钟不可达 | `kubectl -n eap describe pod`、`logs --previous`，确认镜像/探针/资源后重启 |
| EapHighErrorRate | 5xx 比例 > 5% | 按 `trace_id` 定位下游；检查 DB 连接池、模型/引擎依赖 |
| EapHighLatencyP95 | P95 > 2s 持续 10 分钟 | 查慢查询与执行队列；必要时扩容执行服务或降低并发 |
| EapOutboxPublishFailures | 5 分钟内有投递失败 | 检查 audit/agentops 可用性；确认后重放 `event_outbox` 中 RETRY/DEAD 记录 |
| EapGatewayRateLimited | 429 持续出现 | 判断异常流量或阈值过低；调整 `EAP_GATEWAY_RATE_LIMIT` |

所有告警均携带 `service`/`instance` 标签，执行链路用 `trace_id` 关联日志与审计。

## 5. 常见故障

| 现象 | 排查 |
| --- | --- |
| 401 | Token 过期或各服务 `JWT_SECRET` 不一致 |
| 403 `TENANT_003` | 客户端携带了与 Token 不一致的 `x-tenant-id`（网关会剥离，服务端仍会校验） |
| 502 `UPSTREAM_001` | `EAP_<SERVICE>_URL` 错误、目标 Pod 未就绪或网络策略阻断 |
| 429 `RATE_LIMIT_001` | 触发网关限流，检查配额与异常来源 |
| 服务反复重启 | 查看 `/health` 失败原因：数据库不可达、迁移失败、端口冲突 |
| RLS 查询为空 | 事务未设置 `app.tenant_id`，确认使用 `db.session(tenant_id=...)` |
| K8s `ImagePullBackOff` | `latest` 标签需显式 `imagePullPolicy: IfNotPresent`，或推送私有仓库并配置 imagePullSecret |

## 6. 备份与恢复

```bash
# 每日全量备份（示例：单库）
pg_dump -h <host> -p 5432 -U eap -Fc -d agent_registry_db -f registry-$(date +%F).dump

# 恢复演练（季度）
pg_restore -h <host> -U eap -d agent_registry_db_restore --clean --if-exists registry-2026-12-01.dump
```

要求：备份文件异地存放并加密；每次恢复演练记录 RTO/RPO 与数据一致性校验结果。

## 7. 容量与数据保留

- `agent_event` 按时间分区：每月预建未来 2 个月分区，超过保留期（默认 6 个月）的分区先归档再删除。

```bash
cd backend
python scripts/maintain_partitions.py --ahead 2 --retention 6            # 预建 + 检查
python scripts/maintain_partitions.py --ahead 2 --retention 6 --drop-old # 删除过期分区
```

- 建议通过 CronJob 每月 1 日执行（保留策略按租户合同调整）。
- `agent_usage_record` 用于 Token/成本统计，按业务要求单独归档。
- 容量基线：单实例执行服务 20 并发下创建 P95 < 300ms（本地容器实测），扩容以 CPU 与执行队列长度为准。

## 8. 值班交接

- 未关闭告警与最近 24 小时 5xx/429 趋势。
- 正在进行中的发布与灰度比例。
- 数据库备份结果、磁盘余量与慢查询。
- 未完成变更与回滚预案。
