# 安全模型与加固清单

## 1. 身份与凭证

- JWT（HS256）由 IAM 签发，`iss=eap-iam`，Access Token 12 小时、Refresh Token 30 天并轮换。
- 服务端只信任 Token 中的 `user_id / tenant_id / roles / permissions`；`x-tenant-id` 与 Token 不一致返回 `TENANT_003`。
- 内部接口 `/internal/*` 使用 `x-internal-token` 校验，网关会剥离客户端携带的内部凭证与租户头。
- 生产要求：`JWT_SECRET`、`EAP_INTERNAL_TOKEN`、数据库密码必须由密钥管理系统下发（K8s Secret / Vault），禁止提交真实值。

## 2. 租户隔离

| 层次 | 措施 |
| --- | --- |
| 接入层 | 网关剥离 `x-tenant-id`、`x-internal-token` |
| 应用层 | 可信租户上下文（JWT）+ 权限校验（RBAC） |
| 数据层 | 事务级 `set_config('app.tenant_id')` + FORCE RLS |
| 账号层 | 应用账号 `NOSUPERUSER + CREATEDB`，非表 Owner，无 BYPASSRLS |
| 测试 | 跨租户读写/查询自动化用例，必须全部拦截 |

## 3. 网关加固

- 滑动窗口限流：默认 600 次/分钟/客户端（IP + Token 哈希），`EAP_GATEWAY_RATE_LIMIT=0` 可关闭；超限返回 `429 RATE_LIMIT_001` 并带 `Retry-After`。
- 安全响应头：`X-Content-Type-Options: nosniff`、`X-Frame-Options: DENY`、`Referrer-Policy: no-referrer`、`Permissions-Policy`，HTTPS 下追加 HSTS。
- 统一错误结构不回传堆栈；5xx 返回 `SYSTEM_001` 并保留 `trace_id`。
- 请求体大小由框架上限约束；上传走文件服务签名流程，不经过网关转发大文件。

## 4. 网络与部署

- Compose：所有服务位于 `eap` 私有 bridge 网络，仅暴露 gateway(3000)、web(8080/8081)。
- K8s：`deploy/k8s/05-networkpolicy.yaml` 默认拒绝入向，仅允许同命名空间内部调用、Ingress Controller 访问 gateway/web、`monitoring` 命名空间抓取指标。
- 出向保持开放用于访问模型供应商；如需强隔离，收紧为 DNS + 模型 API 白名单。
- 生产必须启用 TLS（Ingress/网关终止），并关闭对公网的 `/metrics` 直接访问。

## 5. 审计

- 登录、租户、权限、Agent 发布、执行创建/结束/取消、文件访问均写审计。
- 审计表追加写，禁止业务账号修改历史记录；审计事件带 `trace_id` 可与执行链路关联。

## 6. 上线前检查清单

- [ ] 替换全部默认密钥，禁用演示账号或修改密码。
- [ ] 确认数据库应用账号非超级用户、非表 Owner。
- [ ] 验证跨租户越权用例全部失败。
- [ ] 配置网关限流阈值与告警规则（`deploy/prometheus/alerts.yml`）。
- [ ] 开启 HTTPS 与安全响应头校验。
- [ ] 检查 K8s Secret 未以明文提交，镜像仓库访问受控。
- [ ] 依赖许可证台账更新（`npm run sbom:generate` → `docs/sbom/licenses.md`）；确认无 AGPL/SSPL 禁止类，当前仅 `psycopg`/`psycopg_pool` 为 LGPL-3.0。
