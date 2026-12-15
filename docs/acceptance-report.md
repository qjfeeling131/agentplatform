# 六周验收报告（V1.0）

验收范围：`agent platform.md` 设计基线中的交付物 D01-D12 与六周验收指标。

## 1. 交付物对照

| 编号 | 交付物 | 状态 | 证据 |
| --- | --- | --- | --- |
| D01 | 总体架构设计 | 已交付 | [architecture.md](file:///F:/pari/Project/agent%20managent/docs/architecture.md) |
| D02 | 公共微服务详细设计 | 已交付 | 6 个服务代码 + [architecture.md](file:///F:/pari/Project/agent%20managent/docs/architecture.md) |
| D03 | ER 图及数据库 DDL | 已交付 | `database/` 11 个库的 DDL、索引、RLS；[database.md](file:///F:/pari/Project/agent%20managent/docs/database.md) |
| D04 | OpenAPI 3.1 | 已交付 | `docs/api/openapi/*.yaml`（11 服务 + 聚合）；网关 `/openapi.json` |
| D05 | 微服务代码 | 已交付 | `backend/services/`、`backend/runtimes/`、`backend/eap_platform/` |
| D06 | DSH Adapter | 已交付（模拟执行） | `backend/runtimes/dsh_adapter/`；真实引擎接入待 DSH POC |
| D07 | LangGraph Adapter | 已交付（模拟执行） | `backend/runtimes/langgraph_adapter/` |
| D08 | AgentOps 监控方案 | 已交付 | AgentOps API + 每服务 `/metrics` + `deploy/prometheus/`（抓取与告警） |
| D09 | K8s 部署配置 | 已交付 | `deploy/k8s`（Kustomize）、`deploy/helm/eap-platform`（Helm） |
| D10 | CI/CD Pipeline | 已交付 | `.github/workflows/ci.yml`（变更检测、契约、测试、构建） |
| D11 | 自动化测试用例 | 已交付 | `backend/tests/`、`tests/performance/load_test.py` |
| D12 | 六周验收报告 | 已交付 | 本文档 |
| — | 依赖 SBOM 与许可证台账（补充） | 已交付 | `docs/sbom/eap-sbom.json`（CycloneDX 1.5）、`docs/sbom/licenses.md`；生成脚本 `backend/scripts/generate_sbom.py` |

## 2. 验收指标

| 维度 | 目标 | 结果 |
| --- | --- | --- |
| 微服务 | 六个公共服务可用 | 通过：IAM/User/Tenant/File/Notification/Audit 独立库与 API |
| 身份认证 | 登录、刷新、注销闭环 | 通过：JWT + Refresh 轮换 + 会话失效 |
| 租户隔离 | 跨租户越权全部拦截 | 通过：RLS + 可信租户上下文 + 越权测试 |
| Agent 管理 | 创建、配置、版本、发布 | 通过：Registry + Lifecycle 全流程 |
| DSH | 至少一次完整执行 | 通过：Adapter 模拟执行 + AEP 闭环（真实引擎待 POC） |
| LangGraph | 至少一次完整执行 | 通过：Adapter 模拟执行 + AEP 闭环 |
| 引擎路由 | 租户/用户/比例灰度 | 通过：`agent_release_rule` + 稳定哈希分流 |
| SSE | 流式输出 | 通过：AEP `/stream` 事件流，网关透传 |
| AgentOps | 状态、Trace、Token、成本 | 通过：执行上报、用量、总览、告警、Trace 查询 |
| 部署 | K8s 可部署 | 通过（minikube 演练）：16/16 Deployment 可用、Ingress 路由与全链路 E2E 验证通过；NetworkPolicy 已在本地 Calico v3.24.5 集群复验真实拦截，生产集群仍建议复验 CNI 差异 |
| 自动化测试 | 核心接口与 E2E 通过 | 通过：pytest 全量（见第 3 节） |
| 文档 | DDL/API/部署/运维 | 已交付：`docs/` 全套 |

## 3. 验证记录

| 项 | 命令 | 结果 |
| --- | --- | --- |
| 后端测试 | `cd backend && python -m pytest -q` | 27 passed（单元 + 集成 + 契约 + 网关安全） |
| 前端构建 | `npm run build` | admin-console 与 agentops-console 均构建成功 |
| 契约导出 | `python backend/scripts/export_openapi.py` | 13 个文件，75 个 API 路径 |
| 容器部署 | `docker compose -f deploy/docker-compose.yml up -d --build` | 17 个容器运行，gateway health=ok |
| SDK 端到端 | `EapClient.login → published_agents → create_execution → stream → result` | DSH 执行 `SUCCEEDED`，801ms，SSE 事件正常 |
| 网关契约 | `GET /openapi.json` | `3.1.0`，75 路径，11 个服务标签 |
| 指标 | `GET /metrics` | `eap_http_requests_total`、`eap_http_request_duration_seconds`、`eap_outbox_publish_total` |
| 指标抓取 | `docker compose --profile observability up -d prometheus` | 14/14 抓取目标 up，5 条告警规则已加载（http://localhost:9091） |
| K8s 部署演练 | `minikube image load` + `kubectl apply -k deploy/k8s` | 18 Pod Running / 16 Deployment 可用，PVC Bound，DSH/LangGraph 执行均 SUCCEEDED，契约 75 路径与指标正常，Web 控制台与 `/api` 代理可用 |
| K8s 可观测性 | `kubectl -n eap port-forward svc/prometheus 19090:9090` | Prometheus 1/1 Running，14/14 抓取目标 up，`eap_http_requests_total` 48 条时序在流动，5 条告警规则加载 |
| K8s Ingress 路由 | `minikube addons enable ingress` + `port-forward svc/ingress-nginx-controller 18080:80` | controller 1/1 Running；`eap.local` 控制台 200、`/api`→网关、`agentops.eap.local` 控制台 200、未知主机 404；经 Ingress 全链路 E2E（登录→建 Agent→发布→DSH 执行 SUCCEEDED→AgentOps 指标）通过 |
| K8s 网络策略实测 | 独立 Calico 集群（minikube `-p eap-netpol --cni=calico`，Calico v3.24.5）应用 `05-networkpolicy.yaml` 后跨/同命名空间探测 | 跨命名空间 `iam:5201` BLOCKED、`gateway:3000` OPEN；同命名空间内部 OPEN；删除全部策略后 `iam:5201` 转为 OPEN（对照）→ 策略真实生效 |
| 性能基线 | `python tests/performance/load_test.py --requests 20 --concurrency 10` | 0 错误；创建 P95 259ms，端到端 P95 1399ms，QPS 7.86，判定 PASS |
| SBOM / 许可证 | `python backend/scripts/generate_sbom.py` | 222 个组件（7 Python + 215 npm）；宽松 220、弱互惠 2（psycopg/psycopg_pool，LGPL-3.0，动态链接可用）、禁止类 0 |

## 4. 风险跟踪（R01-R12）

| ID | 风险 | 关闭情况 |
| --- | --- | --- |
| R01 | DSH Preview 无 POC | 未关闭：已隔离为 Adapter，采用统一协议与模拟执行；真实引擎 POC 仍待执行 |
| R02 | Grafana AGPLv3 | 已决策：不引入 Grafana，采用 Prometheus + AgentOps 自研看板，规避 AGPLv3 分发风险 |
| R03 | RLS + 连接池安全 | 已关闭：事务级 `set_config`、FORCE RLS、越权与回滚测试 |
| R04 | agent_event 写入性能 | 已关闭：时间分区 + 精简索引 + 事件与主表分离 |
| R05 | iam_session 双重状态 | 已关闭：`platform_session` 仅保存业务会话映射 |
| R06 | User ID 与外部 Sub 混用 | 已关闭：内部统一 UUID，外部身份经 `iam_identity` 映射 |
| R07 | 灰度规则存储 | 已关闭：`agent_release_rule` + 优先级 |
| R08 | Outbox Worker | 已关闭：扫描/重试/死信/指标齐备 |
| R09 | DevOps 单点 | 部分关闭：部署文档与一键命令已交付，需第二人演练 |
| R10 | engine_config 无版本化 | 已关闭：`engine_config_schema_version` / `platform_config_schema_version` |
| R11 | Mono-repo CI 策略 | 已关闭：路径变更检测按服务触发 |
| R12 | 性能基线未定义 | 部分关闭：脚本与阈值已交付，生产目标需按容量模型确定 |

## 5. 遗留事项

1. DSH Developer Preview 真实引擎 POC（Go/No-Go 决策）。
2. 看板已决策不引入 Grafana（AgentOps 自研看板 + Prometheus API）；许可证台账仍需随依赖版本更新。
3. 目标生产集群部署与故障演练（本地 minikube 演练已通过，Ingress 路由、全链路 E2E 与 Calico 网络策略拦截均已验证；生产集群建议按 deployment.md 3.2/3.3 复验 CNI 与宿主网络差异）。
4. 真实模型接入后的性能与成本基线重测。
5. SBOM 与许可证台账已生成（`npm run sbom:generate`），依赖升级后需重新执行；LGPL-3.0 的 `psycopg`/`psycopg_pool` 以动态链接方式使用，分发时保留许可证声明即可。
6. CI 配置已交付（`.github/workflows/ci.yml`），需接入 Git 托管平台后启用分支保护与产物归档。
