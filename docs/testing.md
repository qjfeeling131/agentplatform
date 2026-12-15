# 测试体系与 CI

## 1. 测试分层

| 层级 | 位置 | 内容 | 依赖 |
| --- | --- | --- | --- |
| 单元测试 | `backend/tests/test_shared.py`、`test_sdk.py`、`test_platform_http.py` | JWT/RBAC、工具函数、SDK 契约、网关限流与安全头、指标端点 | 无数据库 |
| 集成测试 | `backend/tests/test_integration.py` | 全服务集群：认证闭环、租户隔离、Agent 全生命周期、双引擎、灰度回滚、SSE、审计/通知/文件 | PostgreSQL 16（5433） |
| 契约测试 | CI `contract` job + `docs/api/openapi/` | 重新导出 OpenAPI 3.1 并校验无漂移 | 无数据库 |
| 性能测试 | `tests/performance/load_test.py` | 并发执行、P50/P95/P99、错误率与阈值判定 | 运行中的网关 |
| 安全测试 | 集成测试中的跨租户用例 + `docs/security.md` 清单 | 越权拦截、限流、响应头 | PostgreSQL 16 |

## 2. 本地执行

```bash
# 全部后端测试（集成测试会在 15201-15222 / 13000 启动完整集群）
cd backend && python -m pytest -q

# 指定用例
python -m pytest tests/test_integration.py -q -k "tenant or isolation"
python -m pytest tests/test_platform_http.py -q

# 契约导出
python scripts/export_openapi.py

# 性能基线（需要已启动的网关与至少一个已发布 Agent）
python tests/performance/load_test.py --base-url http://127.0.0.1:3000 \
  --requests 100 --concurrency 20 --p95-ms 5000 --error-rate 0.05
```

集成测试使用 `eap_test_*` 独立数据库与独立端口，结束后自动清理；`EAP_KEEP_TEST_DB=1` 可保留现场。
数据库连接可通过 `EAP_TEST_PG_HOST/PORT/USER/PASSWORD` 覆盖，默认 `127.0.0.1:5433`。

## 3. 覆盖范围（V1.0）

- IAM：登录、刷新、注销、当前身份、错误密码锁定审计。
- User/Tenant：用户 CRUD 与状态、租户创建、成员、配置、配额。
- 租户隔离：跨租户读写被 RLS 拦截；无租户上下文拒绝访问；事务回滚不残留上下文。
- Agent：创建 → 版本 → 提交 → 审批 → 发布 → 运行 → 下线 → 时间线。
- 双引擎：DSH 与 LangGraph 各完成一次执行闭环；引擎信息与可用性可查。
- 灰度：用户/租户/百分比规则命中，发布提升与回滚。
- AEP：执行状态流转、SSE 事件、取消。
- AgentOps：执行上报、用量统计、总览、告警、Trace 查询。
- 审计/通知/文件：事件写入、站内通知、文件上传下载与权限。

## 4. CI（`.github/workflows/ci.yml`）

- 变更检测：`backend/**`、`web/**`、`deploy/**`、契约相关路径分别触发，避免全量构建。
- `contract`：重新生成 OpenAPI 并 `git diff --exit-code`，契约变更必须显式提交。
- `backend`：GitHub Actions 内启动 PostgreSQL 16，创建 `eap` 角色（NOSUPERUSER + CREATEDB）后执行 pytest。
- `web`：`npm ci && npm run build`（两个控制台）。
- `images`：构建后端与两个前端镜像，使用 GHA 缓存，不推送。

## 5. 性能基线说明

具体并发量与 P95 目标需结合部署规格确定。脚本内置阈值参数（`--p95-ms`、`--error-rate`），建议：

| 场景 | 并发 | 目标 P95 | 错误率 |
| --- | --- | --- | --- |
| 控制台常规操作 | 20 | ≤ 500ms | < 1% |
| 执行创建接口 | 20 | ≤ 800ms | < 1% |
| 端到端执行（模拟引擎） | 20 | 按引擎耗时设定 | < 5% |

生产接入真实模型后需重新建立基线，并将结果写入验收报告。
