# 部署与运维

## 1. 本地开发

```bash
# 1) 启动 PostgreSQL（主机 5433，应用账号 eap 由初始化脚本创建）
docker compose -f deploy/docker-compose.yml up -d postgres

# 2) 后端（自动建库建表，gateway:3000，服务:5201-5222）
powershell -NoProfile -ExecutionPolicy Bypass -File backend/run.ps1

# 3) 前端
npm install
npm run dev:admin     # http://localhost:5173
npm run dev:ops       # http://localhost:5174
```

演示账号：`admin / pm / dev / qa / release / user / auditor`，密码 `eap123456`。

## 2. Docker Compose（推荐用于联调）

```bash
docker compose -f deploy/docker-compose.yml up -d --build
docker compose -f deploy/docker-compose.yml ps
```

| 入口 | 地址 |
| --- | --- |
| API Gateway | http://localhost:3000 |
| 管理控制台 | http://localhost:8080 |
| 运营控制台 | http://localhost:8081 |
| 订单中心（仅本机调试） | http://127.0.0.1:18081 |
| 支付中心（仅本机调试） | http://127.0.0.1:18082 |
| PostgreSQL | localhost:5433（用户 `eap` / `eap123456`） |
| Redis | 集群内部 `redis:6379`（不暴露宿主机） |

PostgreSQL 初始化脚本会创建 `eap`、`order_center`、`payment_center` 三个账号及对应数据库。交易服务仅绑定 `127.0.0.1`，生产环境应只允许网关和内部服务访问。

可选可观测性：

```bash
docker compose -f deploy/docker-compose.yml --profile observability up -d prometheus
# Prometheus: http://localhost:9091（宿主 9090 被占用，可用 PROMETHEUS_PORT 覆盖）
# 抓取目标与告警规则见 deploy/prometheus/
```

## 3. Kubernetes

Kustomize（`deploy/k8s`）：

```bash
kubectl apply -k deploy/k8s
kubectl -n eap get pods,svc,ingress
```

Helm（`deploy/helm/eap-platform`）：

```bash
helm upgrade --install eap deploy/helm/eap-platform -n eap --create-namespace \
  --set secrets.jwtSecret="$JWT_SECRET" \
  --set secrets.internalToken="$EAP_INTERNAL_TOKEN" \
  --set postgres.password="$EAP_PG_PASSWORD" \
  --set trade.gatewaySecret="$TRADE_GATEWAY_SECRET" \
  --set trade.internalSecret="$TRADE_INTERNAL_SECRET" \
  --set trade.webhookSecret="$TRADE_WEBHOOK_SECRET" \
  --set trade.credentialKey="$TRADE_CREDENTIAL_KEY"
```

要点：

- 镜像：`eap-backend:latest`、`eap-admin-console:latest`、`eap-agentops-console:latest`、`eap-order-service:latest`、`eap-payment-service:latest`、`redis:7-alpine`。
- 本地集群需先导入镜像：`minikube image load <镜像>` 或推送到私有仓库后修改 image 字段。
- **镜像 tag 为 `latest` 时必须显式声明 `imagePullPolicy: IfNotPresent`**，否则 kubelet 会忽略本地镜像并回源拉取（清单已统一声明）。
- 密钥：`deploy/k8s/01-config.yaml` 中的 Secret 仅作占位，生产由 KMS/Vault/SealedSecret 注入。
- 网络策略：默认拒绝入向，详见 `deploy/k8s/05-networkpolicy.yaml`；策略需 Calico/Cilium 等支持 NetworkPolicy 的 CNI 才会生效。
- 可观测性：Kustomize 已包含 Prometheus（Deployment/Service/ConfigMap 与告警规则），访问：`kubectl -n eap port-forward svc/prometheus 9090:9090`。
- Ingress：依赖 nginx ingress controller；未安装时对象可创建但不会路由。
- 数据库：K8s 内置单实例 postgres 仅用于开发，初始化脚本会创建 `eap`、`order_center`、`payment_center`；生产使用托管 PostgreSQL 16，并通过 `EAP_PG_*` / `ORDER_DB_*` / `PAYMENT_DB_*` 指向。

### 3.1 本地演练记录（minikube v1.29 / Kubernetes v1.26.1）

```bash
minikube start --driver=docker --image-mirror-country=cn
minikube image load eap-backend:latest
minikube image load eap-admin-console:latest
minikube image load eap-agentops-console:latest
minikube image load postgres:16-alpine
minikube addons enable ingress      # 安装 nginx ingress controller，镜像走 registry.k8s.io（受限网络见下方提示）
kubectl apply -k deploy/k8s
kubectl -n eap get deploy,pods,pvc,networkpolicy,ingress
kubectl -n eap port-forward svc/gateway 13000:3000
# 验证 Ingress 路由（宿主无法直连 minikube IP 时，port-forward 控制器到本地）：
kubectl -n ingress-nginx port-forward svc/ingress-nginx-controller 18080:80
curl -H 'Host: eap.local' http://127.0.0.1:18080/            # admin 控制台 200
curl -H 'Host: eap.local' http://127.0.0.1:18080/api/v1/auth/login ...  # /api -> 网关
curl -H 'Host: agentops.eap.local' http://127.0.0.1:18080/   # agentops 控制台 200
```

演练结果：

| 项 | 结果 |
| --- | --- |
| Deployment | 16/16 可用（13 个服务与适配器 + 网关 + 2 个控制台） |
| StatefulSet / PVC | postgres 1/1，PVC `data-postgres-0` Bound（standard StorageClass） |
| Service | 17 个，集群内 DNS 解析正常（`gateway:3000` 健康检查通过） |
| 网关接口 | 登录、已发布 Agent 查询、执行创建、结果查询全部成功 |
| 执行闭环 | DSH 执行 `SUCCEEDED`，801ms |
| Web 控制台 | 页面 200，`/api/v1/*` 经 nginx 反向代理到网关登录成功 |
| Prometheus | 1/1 Running，14/14 抓取目标 up，5 条告警规则加载 |
| NetworkPolicy | 4 条策略对象已下发且配置正确。minikube 默认 bridge CNI 不执行策略（跨命名空间探测 Pod 可直连 `iam:5201`），已在独立 Calico v3.24.5 集群复验拦截真实生效（见 3.3） |
| Ingress | 已启用 `minikube addons enable ingress`，controller 1/1 Running；`eap.local`/`agentops.eap.local` 路由正确（控制台 200、`/api` 转网关、未知主机 404）；经 Ingress 全链路 E2E：登录→建 Agent→发布→DSH 执行 `SUCCEEDED`→AgentOps 指标 |

受限网络环境提示：minikube 会从 `storage.googleapis.com` 下载 kubelet/kubeadm；无法访问时可从镜像站获取对应 deb（如华为云 `repo.huaweicloud.com/kubernetes/apt`）解包后放入 `~/.minikube/cache/linux/amd64/v<版本>/`，控制面镜像使用 `--image-mirror-country=cn` 走阿里云仓库。

### 3.2 生产集群：网络策略执行验证（Calico/Cilium）

minikube 默认 bridge CNI **不执行** NetworkPolicy（已实测：跨命名空间探测 Pod 可直连本应被拒的 `iam`/`postgres`）。生产集群必须使用支持策略的 CNI，并按下述配方验证拦截效果：

```bash
# 1) 部署策略后，在 eap 以外的命名空间起探测 Pod（用任意含 python 的镜像）
kubectl run netpol-probe -n default --image=eap-backend:latest --restart=Never \
  --image-pull-policy=IfNotPresent --command -- python -c "
import socket
for host,port,expect in [('iam.eap.svc.cluster.local',5201,'BLOCKED'),
                          ('postgres.eap.svc.cluster.local',5432,'BLOCKED'),
                          ('gateway.eap.svc.cluster.local',3000,'OPEN')]:
    s=socket.socket(); s.settimeout(3)
    try: s.connect((host,port)); print(host,port,'OPEN', 'expect='+expect)
    except Exception as e: print(host,port,'BLOCKED',type(e).__name__,'expect='+expect)
    finally: s.close()
"
kubectl -n default logs netpol-probe
kubectl -n default delete pod netpol-probe
```

期望（CNI 执行策略时）：

| 目标 | 期望 | 依据 |
| --- | --- | --- |
| `iam.eap:5201` | BLOCKED（超时/拒绝） | `default-deny-ingress` 隔离，非放行来源 |
| `postgres.eap:5432` | BLOCKED | 同上；数据库仅命名空间内部可达 |
| `gateway.eap:3000` | OPEN | `allow-edge-ingress` 从任意命名空间放行 3000/80 |
| 命名空间内部 Pod → 任意服务 | OPEN | `allow-namespace-internal` 放通同命名空间 |

若 `iam`/`postgres` 仍为 OPEN，说明 CNI 未执行策略，需确认 Calico/Cilium 已正确安装并启用策略（Calico：`kubectl get pods -n calico-system`；Cilium：`kubectl get pods -n kube-system -l k8s-app=cilium`）。

Ingress 生产就绪检查：

```bash
kubectl -n eap get ingress           # ADDRESS 非空，controller 已接管
kubectl get pods -n ingress-nginx    # controller 1/1 Running
# 外部访问需配置 DNS：eap.local / agentops.eap.local 指向 ingress controller 对外 IP
# 生产建议启用 TLS（cert-manager + nginx.ingress.kubernetes.io/force-ssl-redirect）
```

### 3.3 本地 Calico 验证记录（NetworkPolicy 真实拦截）

为消除“策略未被执行”的验证盲区，另起独立 profile 用 Calico 复验，不影响主集群：

```bash
minikube start -p eap-netpol --driver=docker --cni=calico --memory=2560 --cpus=2 \
  --image-mirror-country=cn --registry-mirror=https://<加速地址>
kubectl --context eap-netpol apply -f deploy/k8s/00-namespace.yaml -f deploy/k8s/05-networkpolicy.yaml
# 用带 app 标签的测试 Pod 充当服务端点（app=iam:5201、app=gateway:3000），再从不同命名空间探测
```

环境：minikube v1.29 / Kubernetes v1.26.1 / Calico v3.24.5（iptables 数据面）。

| 场景 | 目标 | 实测结果 | 结论 |
| --- | --- | --- | --- |
| `default` → `eap` 跨命名空间 | `iam:5201` | BLOCKED（TimeoutError） | `default-deny-ingress` 生效 |
| `default` → `eap` 跨命名空间 | `gateway:3000` | OPEN | `allow-edge-ingress` 生效 |
| `eap` 命名空间内部 Pod | `iam:5201` | OPEN | `allow-namespace-internal` 生效 |
| 删除全部策略（对照） | `iam:5201` | OPEN | 证明拦截来自策略，而非网络或服务故障 |
| 删除全部策略（对照） | `gateway:3000` | OPEN | 同上 |

验证要点（易踩的坑）：

- `allow-prometheus-scrape` 使用 `podSelector: {}`，会选中命名空间内**全部 Pod**，因此它本身也构成隔离。只删 `default-deny-ingress` 流量仍被拒，A/B 对照必须删除全部策略。
- 受限网络下 `--image-mirror-country=cn` 会把 Calico 镜像一并改写到 `registry.cn-hangzhou.aliyuncs.com/google_containers/*`（该仓库无 Calico），导致 `ImagePullBackOff`。处理：把 DaemonSet/Deployment 的镜像改回 `docker.io/calico/*`，在宿主 `docker pull` 后 `minikube image load -p eap-netpol <镜像>`。
- kubelet 需要 `registry.k8s.io/pause:3.6`；受限网络下从镜像站拉取后打 tag 到节点 Docker 内即可。
- 验证完成后 `minikube delete -p eap-netpol` 回收资源；主集群 profile 不受影响。

结论：NetworkPolicy 在支持策略的 CNI 上按设计生效，清单无需修改。生产集群仍建议按 3.2 配方复验一次（CNI 版本、主机防火墙、节点网卡差异可能影响结果）。

## 4. 主要配置项

| 变量 | 说明 | 默认 |
| --- | --- | --- |
| `EAP_PG_HOST/PORT/USER/PASSWORD` | 数据库连接 | 127.0.0.1:5433 / eap |
| `EAP_PG_POOL_SIZE` | 连接池上限 | 8 |
| `EAP_<SERVICE>_URL` | 服务地址覆盖（`-` 转 `_` 大写） | 按端口表推导 |
| `JWT_SECRET` | JWT 签名密钥 | 开发默认值（必须替换） |
| `EAP_INTERNAL_TOKEN` | 服务间内部凭证 | 开发默认值（必须替换） |
| `TRADE_GATEWAY_SECRET` | 网关/内部服务访问交易服务的 HMAC 密钥 | 开发默认值（必须替换） |
| `TRADE_INTERNAL_SECRET` | 支付中心 → 订单中心事件签名密钥 | 开发默认值（必须替换） |
| `TRADE_WEBHOOK_SECRET` | 订单/支付业务回调签名密钥 | 开发默认值（必须替换） |
| `EAP_GATEWAY_RATE_LIMIT` | 网关每分钟限流，0 关闭 | 600 |
| `EAP_REDIS_URL` | 网关共享限流地址；为空则退回单进程内存限流 | 空 |
| `EAP_EXECUTION_MONITOR_WORKERS` | AEP 执行监控线程池大小 | 8 |
| `EAP_EXECUTION_MAX_SECONDS` | 单次执行监控超时（超时标记 FAILED） | 3600 |
| `EAP_SEED_DEMO_DATA` | 是否初始化 AgentOps 演示数据 | 0 |
| `DSH_BASE_URL` / `LANGGRAPH_BASE_URL` | 真实引擎地址；为空时使用内置模拟器 | 空 |
| `ORDER_DB_URL/USER/PASSWORD` | 订单中心数据库连接 | 本地 Compose 默认值 |
| `PAYMENT_DB_URL/USER/PASSWORD` | 支付中心数据库连接 | 本地 Compose 默认值 |
| `EAP_RUNTIME_SPEED` | 引擎模拟执行速度倍率 | 1.0 |
| `EAP_FILE_DIR` | 文件服务本地存储目录 | `./data/files` |

## 5. 验证与排障

```bash
curl -s localhost:3000/health
curl -s localhost:3000/api-contract
curl -s localhost:3000/metrics | head
curl -s -X POST localhost:3000/api/v1/iam/token \
  -H 'content-type: application/json' \
  -d '{"username":"admin","password":"eap123456"}'
```

- 服务无法启动：先看 `/health` 与日志中的 `无法连接 PostgreSQL`；K8s 下确认 `EAP_PG_HOST` 可解析。
- 401：Token 过期或 `JWT_SECRET` 不一致（网关与服务必须相同）。
- 403 `TENANT_003`：请求头租户与 Token 不一致，检查前端是否携带了自定义 `x-tenant-id`。
- 502 `UPSTREAM_001`：下游服务未就绪，检查 `EAP_<SERVICE>_URL` 与网络策略。
- 429：触发限流，调整 `EAP_GATEWAY_RATE_LIMIT` 或排查异常流量。

## 6. 备份与恢复

```bash
# 备份
docker exec eap-postgres-1 pg_dump -U postgres -Fc -f /tmp/eap.dump postgres
docker cp eap-postgres-1:/tmp/eap.dump ./eap.dump

# 恢复（示例：单库）
pg_restore -h 127.0.0.1 -p 5433 -U eap -d agent_registry_db --clean --if-exists eap.dump
```

按季度执行恢复演练，记录 RTO/RPO；生产启用 WAL 归档与时间点恢复。
