本次按前面已经确认的架构决策，形成一套可进入研发评审、架构评审和任务分配阶段的正式设计基线。

这次不是重新设计一套系统，而是把此前分散确定的架构、微服务边界、双引擎运行机制、数据隔离和研发计划统一收敛，确保产品平台、公共微服务和基础设施能够并行建设，六周内形成可运行、可集成、可验证的第一阶段成果。
Agent 管理平台研发交付设计基线 V1.0
项目总体定位
研发基线
核心架构：微服务 + 双引擎 + 统一运营管理
- 部署模式：Docker + Kubernetes。
- Agent 引擎：DSH + LangGraph 双引擎。
- 产品定位：同时支持企业内部使用和对外平台化服务。
- 构建模式：可视化构建 + 专业开发。
- 部署模式：Hybrid，支持公有云、私有化及混合部署。
- 公共能力：IAM、User、Tenant、File、Notification、Audit。
- 运营能力：AgentOps 统一监控、质量分析、资源消耗和 Token 成本管理。
- 研发策略：公共微服务与 DSH POC 并行，先定接口和数据契约，再进行业务开发。
  
  六周交付目标
建成公共微服务第一批能力，完成双引擎接入、Agent 创建与运行、租户隔离、统一监控，以及一套可部署、可测试的研发环境。
一、总体架构设计
1.1 架构设计原则
设计原则	具体要求
控制面与运行面分离	Agent 配置、权限、发布与 Agent 执行运行解耦
公共能力独立	公共微服务可以被 Agent 平台和其他业务系统复用
引擎解耦	DSH、LangGraph 不直接耦合平台业务
数据权责清晰	每个微服务拥有自己的业务数据
租户隔离	服务端可信 Tenant Context，不接受客户端任意指定租户
可观测性统一	Execution、Event、Trace 统一关联
渐进式基础设施	避免早期引入不必要的中间件和集群复杂度
可演进	支持后续增加引擎、模型、插件及业务系统
1.2 总体逻辑架构
cloud.tencent.com
建议采用以下逻辑分层：
┌─────────────────────────────────────────────┐
│                 接入层                      │
│  Web Console | OpenAPI | SDK | Business App │
└──────────────────────┬──────────────────────┘
                       │
┌──────────────────────▼──────────────────────┐
│                API Gateway                  │
│       APISIX / Authentication / Routing     │
└──────────────────────┬──────────────────────┘
                       │
┌──────────────────────▼──────────────────────┐
│              Platform Control Plane         │
│                                             │
│  IAM       User       Tenant      Permission│
│  File      Notification          Audit      │
│  Agent Registry      Agent Lifecycle        │
│  Model Registry      Skill Registry         │
│  Plugin Registry     AgentOps                │
│  Billing             Release Management     │
└──────────────────────┬──────────────────────┘
                       │
┌──────────────────────▼──────────────────────┐
│              Agent Execution Plane          │
│                                             │
│  Agent Execution Platform (AEP)             │
│  ┌───────────────────────────────────────┐  │
│  │ Runtime Adapter                       │  │
│  │                                       │  │
│  │ DSH Runtime       LangGraph Runtime   │  │
│  │                                       │  │
│  │ Engine Router     Traffic Router      │  │
│  │ Version Manager   Gray Release        │  │
│  └───────────────────────────────────────┘  │
│                                             │
│  Model Adapter | Tool/MCP | Skill | RAG     │
└──────────────────────┬──────────────────────┘
                       │
┌──────────────────────▼──────────────────────┐
│             Observability Plane             │
│                                             │
│  Metrics | Logs | Traces | Events           │
│  Execution Quality | Token | Cost | Alerts  │
│                                             │
│  Prometheus | Grafana | Elasticsearch       │
│  Jaeger                                    │
└─────────────────────────────────────────────┘
1.3 平台微服务划分
将平台分成三个服务域。
服务域	微服务	核心职责	优先级
公共基础域	IAM	身份认证、登录、Token	P0
公共基础域	User	用户、用户资料、状态	P0
公共基础域	Tenant	租户、组织、租户配置	P0
公共基础域	File	文件元数据、存储访问	P1
公共基础域	Notification	消息通知、模板	P1
公共基础域	Audit	操作审计、安全审计	P1
Agent 管理域	Agent Registry	Agent 定义、版本、配置	P0
Agent 管理域	Agent Lifecycle	创建、发布、下线	P0
Agent 管理域	Model Registry	模型配置和模型供应商	P1
Agent 管理域	Skill Registry	Skill 注册及版本管理	P1
Agent 管理域	Plugin Registry	工具、MCP 插件管理	P1
运行管理域	AEP	Agent 统一执行入口	P0
运行管理域	Runtime Adapter	DSH/LangGraph 适配	P0
运行管理域	AgentOps	执行监控、质量及成本	P0
运行管理域	Release Manager	灰度发布、流量路由	P0
运营管理域	Billing	用量计量及费用核算	P2
重要边界：

公共微服务不属于 Agent 平台专属模块。后续外卖站点管理系统等独立业务系统，可以复用 IAM、User、Tenant、File、Notification、Audit，但其业务数据、业务逻辑、业务发布和 Agent 平台保持独立。

这也意味着公共微服务需要以独立产品能力进行设计，而不是把公共代码简单抽取出来。
二、公共微服务详细设计
公共微服务是整个系统的基础。本阶段必须先确定服务边界、数据归属、API 契约和安全模型，否则后续 Agent 平台和其他业务系统会出现重复建设。
2.1 公共微服务边界
公共微服务依赖关系
IAM 身份认证中心

登录、认证、Token、OAuth2/OIDC
User 用户中心

用户、资料、状态
Tenant 租户中心

租户、组织、成员关系
File

文件服务
Notification

消息服务
Audit

审计服务
上层消费者：Agent 管理平台、独立小程序业务系统及其他企业应用。每个消费者拥有自己的业务数据库和发布周期。
2.2 IAM 身份认证服务
服务定位： 全平台统一身份认证入口。
功能模块	具体功能	研发要求
登录认证	账号密码、验证码、第三方登录	支持扩展认证方式
Token 管理	Access Token、Refresh Token	JWT + 轮换机制
单点登录	OAuth2、OIDC	支持多个业务应用
应用管理	Client ID、Secret	每个业务应用独立注册
会话管理	登录设备、会话失效	支持主动踢出
安全策略	登录失败、锁定、密码策略	支持配置化
权限校验	身份与权限上下文	不承担复杂业务授权
建议采用：
- Keycloak：身份认证、OIDC、OAuth2。
- APISIX：API 入口、JWT 校验、流量控制。
- 内部 IAM Service：平台统一认证接口、应用身份映射和业务认证策略。
这里需要明确：Keycloak 是身份认证基础设施，IAM Service 是平台统一身份服务门面，不建议重复开发一套完整认证引擎。
2.3 User 用户服务
功能模块	核心数据	说明
用户档案	user_id、姓名、邮箱、手机号	用户基础信息
用户状态	status、deleted_at	启用、禁用、注销
用户资料	avatar、language、timezone	扩展资料
用户关联	identity、tenant_membership	关联身份和租户
用户查询	用户列表、详情、批量查询	服务间调用
设计原则：
1. User 服务拥有用户资料数据。
2. IAM 管理认证凭证，User 不存储密码。
3. 用户可以加入多个 Tenant。
4. 用户身份与业务应用身份解耦。
5. 用户删除采用软删除和生命周期管理。
2.4 Tenant 租户服务
Tenant 是多租户体系的核心，必须同时管理租户、组织、成员关系和隔离策略。

核心对象：
对象	主要字段	说明
Tenant	tenant_id、name、status	租户主体
Organization	org_id、tenant_id	租户内部组织
Membership	user_id、tenant_id	用户与租户关系
Tenant Config	config_key、config_value	租户配置
Tenant Policy	isolation_mode	数据隔离策略
Tenant Quota	resource_type、quota	资源配额
2.4.1 Tenant 数据隔离策略
确定采用分级隔离
不建议一开始就采用每个租户独立数据库，也不建议所有客户永久共用一套数据库。

采用三级隔离：
隔离等级	方式	适用场景	优先级
L1	共享数据库、共享 Schema、tenant_id	普通租户	默认
L2	独立 Schema 或独立数据库	中大型客户	按需
L3	独立数据库 + 独立 Namespace	高安全要求客户	按需
首期实际实施：
- Tenant、User、IAM 各自拥有独立数据库。
- Agent 业务数据库使用共享 Schema + tenant_id。
- PostgreSQL RLS 作为数据库层第二道隔离防线。
- 高安全租户预留独立数据库和 Namespace 部署能力。
- 不在第一期实现完整的数据库自动分片和租户迁移平台。
2.4.2 租户身份传递
Client Request
      │
      ▼
APISIX
      │ JWT Validation
      ▼
IAM / Tenant Context
      │
      ├── user_id
      ├── tenant_id
      ├── app_id
      ├── roles
      └── permissions
      │
      ▼
Business Microservice
      │
      ├── Tenant Context Validation
      ├── Data Scope Validation
      └── PostgreSQL RLS
关键安全要求：
- Tenant ID 必须来自服务端验证后的可信身份上下文。
- 禁止直接信任客户端 Header 中的 tenant_id。
- 服务间调用采用服务身份认证。
- 跨租户操作必须有明确授权和审计记录。
- 数据库连接池必须在事务内设置租户上下文，事务结束自动清理。
2.5 File 文件服务
功能	设计
文件上传	直传对象存储、服务端签名
文件下载	临时授权 URL
文件元数据	文件名、类型、大小、哈希
权限管理	Tenant、User、业务资源关联
生命周期	上传、使用、归档、删除
安全	文件类型校验、恶意文件扫描扩展
建议存储架构：
- 元数据：PostgreSQL。
- 文件实体：S3 兼容对象存储。
- 缓存：Redis。
- 文件访问：短时有效签名 URL。
2.6 Notification 通知服务
采用统一通知抽象层：
Business Service
      │
      ▼
Notification Service
      │
      ├── Template Engine
      ├── Channel Adapter
      │      ├── Email
      │      ├── SMS
      │      ├── In-App
      │      └── Webhook
      │
      ├── Retry
      └── Delivery Record
第一阶段完成站内通知、邮件接口、模板管理、发送记录和失败重试。

短信、企业微信等渠道通过 Adapter 扩展，不与业务代码绑定。
2.7 Audit 审计服务
审计服务必须区分业务日志和安全审计。
审计类型	记录内容
登录审计	登录、退出、失败、异常登录
用户审计	用户新增、修改、禁用
租户审计	租户创建、配置变更
权限审计	角色、权限变更
Agent 审计	Agent 创建、修改、发布
数据审计	敏感数据访问、导出
管理审计	管理员操作
核心字段：

audit_id、tenant_id、user_id、app_id、action、resource_type、resource_id、result、ip、trace_id、created_at

审计日志采用追加写入，不允许普通业务账号修改历史记录。
2.8 公共服务 API 规范
统一 API 前缀：

/api/v1/{service}/{resource}

核心接口定义：
服务	Method	API	用途
IAM	POST	/api/v1/iam/token	获取 Token
IAM	POST	/api/v1/iam/logout	注销
User	GET	/api/v1/users/me	当前用户
User	GET	/api/v1/users/{id}	用户详情
Tenant	POST	/api/v1/tenants	创建租户
Tenant	GET	/api/v1/tenants/current	当前租户
Tenant	GET	/api/v1/tenants/{id}/members	成员列表
File	POST	/api/v1/files/presign	获取上传授权
File	GET	/api/v1/files/{id}	文件详情
Notification	POST	/api/v1/notifications/send	发送通知
Audit	POST	/api/v1/audits/events	写入审计事件
统一响应结构：
{
  "code": "SUCCESS",
  "message": "success",
  "data": {},
  "trace_id": "trace-uuid"
}
统一错误码：
错误码	含义
AUTH_001	未认证
AUTH_002	Token 失效
AUTH_003	无权限
TENANT_001	租户不存在
TENANT_002	租户无效
TENANT_003	租户数据越权
RESOURCE_001	资源不存在
SYSTEM_001	系统内部错误
所有 API 必须提供 OpenAPI 3.1 契约，接口版本升级必须兼容现有消费者，破坏性变更通过新版本处理。
三、Agent 双引擎架构设计
3.1 核心设计
DSH 和 LangGraph 都作为独立 Runtime，不直接暴露给前端，也不允许业务服务直接调用某一个引擎。

统一通过 AEP（Agent Execution Platform）执行。
双引擎执行架构
Agent 管理平台

Agent Definition / Version / Release
AEP 统一执行入口
Engine Router

引擎选择
Traffic Router

流量分配
Runtime Adapter

协议转换
Execution Manager

生命周期管理
DSH Runtime
首期重点
标准 Agent 执行
LangGraph Runtime
并行接入
复杂工作流执行
统一 AgentOps

Execution / Event / Trace / Token / Cost / Quality
3.2 统一 Agent Definition
平台必须定义统一 Agent 数据模型，避免 Agent 配置被某个引擎绑死。

核心结构：
{
  "agent_id": "agent_001",
  "tenant_id": "tenant_001",
  "name": "智能客服",
  "description": "企业智能客服Agent",
  "engine": {
    "type": "DSH",
    "version": "1.0"
  },
  "agent_version": "1.0.0",
  "model_config": {
    "provider": "deepseek",
    "model": "deepseek-chat"
  },
  "skills": [],
  "tools": [],
  "knowledge_bases": [],
  "execution_config": {
    "timeout": 120,
    "max_retries": 2
  }
}
注意：上面是平台标准模型，不是要求 DSH 和 LangGraph 使用完全相同的底层配置。各引擎专属参数放入 engine_config 扩展对象，并由 Adapter 转换。
3.3 统一运行协议
所有引擎适配器必须实现：
接口	说明
createExecution	创建执行任务
startExecution	启动执行
getExecution	查询执行状态
cancelExecution	取消执行
streamExecution	SSE 流式输出
getExecutionResult	获取执行结果
healthCheck	引擎健康检查
统一执行状态：
PENDING
   ↓
QUEUED
   ↓
RUNNING
   ├── WAITING_INPUT
   ├── RETRYING
   ├── SUCCEEDED
   ├── FAILED
   └── CANCELLED
统一事件结构：
{
  "event_id": "evt_001",
  "execution_id": "exec_001",
  "tenant_id": "tenant_001",
  "agent_id": "agent_001",
  "engine": "DSH",
  "event_type": "TOKEN_USAGE",
  "trace_id": "trace_001",
  "timestamp": "2026-12-12T08:00:00Z",
  "payload": {}
}
3.4 灰度发布和流量路由
支持四个维度：
- Tenant 灰度。
- User 灰度。
- Agent 灰度。
- 流量百分比灰度。
路由优先级：
指定用户规则
    ↓
指定租户规则
    ↓
Agent版本规则
    ↓
百分比规则
    ↓
默认引擎规则
必须使用稳定的用户/租户哈希进行百分比分流，避免同一用户每次请求落到不同引擎。

双引擎切换时，不能只切换配置，还必须处理：
1. 执行中任务继续在原引擎完成。
2. 新请求按新路由策略执行。
3. 会话状态不能默认跨引擎直接迁移。
4. 引擎故障时，只有具备幂等保障且允许重试的任务才能自动切换。
5. 对外统一返回错误码和执行状态。
3.5 AgentOps 统一监控
监控分为五类：
监控维度	核心指标
运行状态	执行次数、成功率、失败率、并发数
执行质量	响应时间、任务完成率、工具调用成功率
资源消耗	CPU、内存、容器资源
模型成本	Prompt Token、Completion Token、总 Token、费用
运营分析	Agent 活跃数、用户使用数、租户使用量
关键指标：
- Agent 成功率。
- P50/P95/P99 执行耗时。
- 模型调用成功率。
- Tool 调用成功率。
- Token 消耗量。
- 单次执行成本。
- 单租户资源消耗。
四、可商用基础设施与开源组件选型
这里同步修订前面讨论的 Loki、Tempo、ES、Jaeger 方案。
4.1 可观测性选型
建议采用 OpenSearch + Jaeger
需要特别区分 Elasticsearch 和 OpenSearch 的许可证。
组件	推荐选型	许可证	用途
Metrics	Prometheus	Apache 2.0	指标采集
Dashboard	Grafana OSS	AGPLv3	指标展示
Log	OpenSearch	Apache 2.0	日志检索
Trace	Jaeger	Apache 2.0	分布式追踪
Collector	OpenTelemetry Collector	Apache 2.0	遥测采集
Alert	Prometheus Alertmanager	Apache 2.0	告警
Jaeger 官方项目采用 Apache 2.0。GitHub+1


OpenSearch 官方明确采用 Apache 2.0，允许将其商业化、集成到产品及服务中。OpenSearch+1


为什么不直接选择 Elasticsearch？

Elasticsearch 当前源码存在 AGPLv3、SSPL、Elastic License 2.0 等不同授权路径，默认发行版采用 Elastic License 2.0。该许可证对提供托管服务有明确限制，因此不能简单将其视为 Apache 2.0 的完全替代品。GitHub+2


如果产品未来以多租户 SaaS 形式向客户提供能力，建议优先选择 OpenSearch，减少许可证合规的不确定性。

另外，Grafana OSS 本身也是 AGPLv3。若企业的要求是所有依赖组件均不得使用 AGPLv3，则需要单独替换 Grafana，不能因为替换了 Loki 和 Tempo 就认为整套监控方案已经满足要求。
4.2 基础设施组件清单
层级	组件	首期是否部署	说明
容器化	Docker	是	镜像构建
容器编排	Kubernetes	是	集群管理
API Gateway	APISIX	是	API 统一入口
数据库	PostgreSQL	是	业务数据
缓存	Redis	是	缓存、会话、限流
配置中心	Nacos	是	服务配置、注册
身份认证	Keycloak	是	OIDC/OAuth2
指标监控	Prometheus	是	Metrics
日志检索	OpenSearch	是	Logs
分布式追踪	Jaeger	是	Traces
遥测采集	OpenTelemetry	是	统一遥测
可视化	Grafana	是	监控看板，需许可证审核
消息队列	Kafka	暂缓	按业务量引入
工作流	Temporal	暂缓	复杂长流程再引入
权限引擎	OpenFGA	暂缓	复杂关系授权再引入
4.3 Kafka 引入时机
首期不强制部署 Kafka
这是本次架构需要明确的重要决策。

早期引入 Kafka 会增加：
- 集群部署和运维成本。
- Topic、Partition 管理。
- 消费者组管理。
- 消息顺序及重复消费处理。
- 消息积压和故障排查成本。
建议采用三阶段策略：
阶段	方案	目标
第1阶段	PostgreSQL + Transactional Outbox	先保证数据一致性
第2阶段	Outbox Worker + 内部事件分发	支持异步通知、审计、统计
第3阶段	Kafka	支持高吞吐、多消费者、跨服务事件
首期就建立事件发布接口和 Outbox 表，业务服务不直接依赖 Kafka SDK。

引入 Kafka 的触发条件：
1. 多个独立消费者需要持续消费同一事件流。
2. 事件吞吐量和积压量超过数据库轮询方案的可接受范围。
3. 需要跨服务持久化消息和消费者组机制。
4. 异步事件已经成为平台核心链路。
不要以服务数量作为引入 Kafka 的唯一依据。
4.4 基础设施部署拓扑
                   Internet
                      │
                Load Balancer
                      │
                   APISIX
                      │
             Kubernetes Cluster
                      │
    ┌─────────────────┼──────────────────┐
    │                 │                  │
 Control Plane    Runtime Plane    Observability
    │                 │                  │
 IAM/User/Tenant   DSH Runtime       Prometheus
 File/Notify       LangGraph         OpenSearch
 Audit             AEP               Jaeger
 Agent Registry    Adapter           Grafana
    │                 │                  │
    └─────────────────┼──────────────────┘
                      │
               Data Infrastructure
                      │
          ┌───────────┼───────────┐
          │           │           │
      PostgreSQL    Redis     Object Storage
4.5 首期部署规格建议
以下是开发及集成环境的起始规划，不是生产容量承诺。
资源	建议配置	说明
K8s 节点	3 台，每台 4C8G	开发集群起点
PostgreSQL	4C8G	独立部署或托管
Redis	2C4G	首期缓存
OpenSearch	4C8G	单节点开发验证，生产需集群
Jaeger	2C4G	初期可单副本
Prometheus	2C4G	指标采集
Keycloak	2C4G	身份服务
Nacos	2C4G	注册及配置
对象存储	按需	文件存储
生产环境至少需要考虑数据库高可用、OpenSearch 多节点、Jaeger 存储持久化、监控数据保留、备份恢复、资源隔离及故障域设计。
五、数据库规范及核心 DDL
5.1 数据库总体规范
PostgreSQL 统一规范
规范项	统一要求
数据库	PostgreSQL
主键	UUID，服务内部统一生成
主键字段	id
租户字段	tenant_id
创建时间	created_at
更新时间	updated_at
删除时间	deleted_at
状态字段	status
字符集	UTF-8
时间类型	TIMESTAMPTZ，统一 UTC
金额	NUMERIC，不使用 FLOAT
JSON 扩展	JSONB
表名	snake_case
字段名	snake_case
索引	tenant_id + 业务查询字段
数据迁移	Flyway 或 Liquibase
数据权限	服务独占 + PostgreSQL RLS
数据库必须按微服务独立拥有。
微服务	数据库
IAM	agent_iam_db
User	agent_user_db
Tenant	agent_tenant_db
File	agent_file_db
Notification	agent_notification_db
Audit	agent_audit_db
Agent Registry / Lifecycle	agent_registry_db
AgentOps	agent_ops_db
这里的独立数据库是逻辑数据所有权要求。首期可以部署在同一 PostgreSQL 集群中，后续按负载和安全要求拆分物理实例。
5.2 IAM 数据库
核心表：
CREATE TABLE iam_application (
    id UUID PRIMARY KEY,
    app_code VARCHAR(64) NOT NULL UNIQUE,
    app_name VARCHAR(128) NOT NULL,
    client_id VARCHAR(128) NOT NULL UNIQUE,
    client_secret_hash VARCHAR(255),
    redirect_uris JSONB DEFAULT '[]',
    status VARCHAR(20) NOT NULL DEFAULT 'ACTIVE',
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT NOW()
);

CREATE TABLE iam_identity (
    id UUID PRIMARY KEY,
    user_id UUID NOT NULL,
    identity_type VARCHAR(32) NOT NULL,
    identity_value VARCHAR(255) NOT NULL,
    provider VARCHAR(64) NOT NULL,
    status VARCHAR(20) NOT NULL DEFAULT 'ACTIVE',
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    UNIQUE(identity_type, identity_value, provider)
);

CREATE TABLE iam_session (
    id UUID PRIMARY KEY,
    user_id UUID NOT NULL,
    app_id UUID,
    refresh_token_hash VARCHAR(255) NOT NULL,
    expires_at TIMESTAMPTZ NOT NULL,
    revoked_at TIMESTAMPTZ,
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW()
);
注意：如果 Keycloak 是凭证和会话的权威存储，则不要再将其凭证数据复制到上述表中。上述表只保存平台自有的应用和身份映射数据，避免双重身份源。
5.3 User 数据库
CREATE TABLE sys_user (
    id UUID PRIMARY KEY,
    username VARCHAR(128),
    display_name VARCHAR(128) NOT NULL,
    email VARCHAR(255),
    phone VARCHAR(32),
    avatar_url TEXT,
    status VARCHAR(20) NOT NULL DEFAULT 'ACTIVE',
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    deleted_at TIMESTAMPTZ
);

CREATE UNIQUE INDEX uk_user_email_active
ON sys_user(email)
WHERE email IS NOT NULL AND deleted_at IS NULL;
用户表不放置租户 ID，因为一个用户可能加入多个租户。租户成员关系由 Tenant 服务维护。
5.4 Tenant 数据库
CREATE TABLE sys_tenant (
    id UUID PRIMARY KEY,
    tenant_code VARCHAR(64) NOT NULL UNIQUE,
    tenant_name VARCHAR(128) NOT NULL,
    isolation_mode VARCHAR(20) NOT NULL DEFAULT 'SHARED',
    status VARCHAR(20) NOT NULL DEFAULT 'ACTIVE',
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT NOW()
);

CREATE TABLE sys_tenant_member (
    id UUID PRIMARY KEY,
    tenant_id UUID NOT NULL,
    user_id UUID NOT NULL,
    member_role VARCHAR(32) NOT NULL DEFAULT 'MEMBER',
    status VARCHAR(20) NOT NULL DEFAULT 'ACTIVE',
    joined_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    UNIQUE(tenant_id, user_id)
);

CREATE TABLE sys_tenant_config (
    id UUID PRIMARY KEY,
    tenant_id UUID NOT NULL,
    config_key VARCHAR(128) NOT NULL,
    config_value JSONB NOT NULL,
    updated_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    UNIQUE(tenant_id, config_key)
);
注意：Tenant 数据库内的 user_id 是跨服务引用 ID，不设置指向 User 数据库的跨库外键。
5.5 Agent Registry 数据库
CREATE TABLE agent_definition (
    id UUID PRIMARY KEY,
    tenant_id UUID NOT NULL,
    agent_code VARCHAR(64) NOT NULL,
    agent_name VARCHAR(128) NOT NULL,
    description TEXT,
    status VARCHAR(20) NOT NULL DEFAULT 'DRAFT',
    current_version_id UUID,
    created_by UUID NOT NULL,
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    deleted_at TIMESTAMPTZ,
    UNIQUE(tenant_id, agent_code)
);

CREATE TABLE agent_version (
    id UUID PRIMARY KEY,
    tenant_id UUID NOT NULL,
    agent_id UUID NOT NULL,
    version VARCHAR(32) NOT NULL,
    engine_type VARCHAR(32) NOT NULL,
    engine_version VARCHAR(64),
    agent_config JSONB NOT NULL,
    engine_config JSONB NOT NULL,
    publish_status VARCHAR(20) NOT NULL DEFAULT 'DRAFT',
    created_by UUID NOT NULL,
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    UNIQUE(agent_id, version)
);

CREATE TABLE agent_release (
    id UUID PRIMARY KEY,
    tenant_id UUID NOT NULL,
    agent_id UUID NOT NULL,
    agent_version_id UUID NOT NULL,
    release_status VARCHAR(20) NOT NULL,
    traffic_percentage INTEGER NOT NULL DEFAULT 100,
    release_config JSONB NOT NULL DEFAULT '{}',
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW()
);
5.6 AgentOps 数据库
CREATE TABLE agent_execution (
    id UUID PRIMARY KEY,
    tenant_id UUID NOT NULL,
    agent_id UUID NOT NULL,
    agent_version_id UUID NOT NULL,
    engine_type VARCHAR(32) NOT NULL,
    user_id UUID,
    session_id UUID,
    trace_id VARCHAR(128) NOT NULL,
    execution_status VARCHAR(32) NOT NULL,
    started_at TIMESTAMPTZ,
    finished_at TIMESTAMPTZ,
    duration_ms BIGINT,
    error_code VARCHAR(64),
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW()
);

CREATE INDEX idx_execution_tenant_time
ON agent_execution(tenant_id, created_at DESC);

CREATE INDEX idx_execution_trace
ON agent_execution(trace_id);

CREATE TABLE agent_usage_record (
    id UUID PRIMARY KEY,
    tenant_id UUID NOT NULL,
    execution_id UUID NOT NULL,
    model_provider VARCHAR(64),
    model_name VARCHAR(128),
    prompt_tokens BIGINT NOT NULL DEFAULT 0,
    completion_tokens BIGINT NOT NULL DEFAULT 0,
    total_tokens BIGINT NOT NULL DEFAULT 0,
    estimated_cost NUMERIC(20, 8) NOT NULL DEFAULT 0,
    currency VARCHAR(8) NOT NULL DEFAULT 'USD',
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW()
);

CREATE TABLE agent_event (
    id UUID PRIMARY KEY,
    tenant_id UUID NOT NULL,
    execution_id UUID NOT NULL,
    event_type VARCHAR(64) NOT NULL,
    event_payload JSONB NOT NULL DEFAULT '{}',
    trace_id VARCHAR(128),
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW()
);
5.7 Transactional Outbox
六周内不部署 Kafka，但要预留标准事件机制。
CREATE TABLE event_outbox (
    id UUID PRIMARY KEY,
    aggregate_type VARCHAR(64) NOT NULL,
    aggregate_id UUID NOT NULL,
    tenant_id UUID,
    event_type VARCHAR(128) NOT NULL,
    payload JSONB NOT NULL,
    status VARCHAR(20) NOT NULL DEFAULT 'PENDING',
    retry_count INTEGER NOT NULL DEFAULT 0,
    next_retry_at TIMESTAMPTZ,
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    published_at TIMESTAMPTZ
);

CREATE INDEX idx_outbox_pending
ON event_outbox(status, next_retry_at, created_at);
Outbox 必须与业务数据在同一事务内写入。消费者使用事件 ID 实现幂等，失败事件支持重试和死信记录。
5.8 PostgreSQL RLS 隔离示例
ALTER TABLE agent_definition
ENABLE ROW LEVEL SECURITY;

ALTER TABLE agent_definition
FORCE ROW LEVEL SECURITY;

CREATE POLICY tenant_isolation_policy
ON agent_definition
USING (
    tenant_id = current_setting(
        'app.tenant_id', true
    )::UUID
)
WITH CHECK (
    tenant_id = current_setting(
        'app.tenant_id', true
    )::UUID
);
事务中设置：
BEGIN;

SET LOCAL app.tenant_id =
'00000000-0000-0000-0000-000000000001';

SELECT * FROM agent_definition;

COMMIT;
生产实施必须额外保证：
- 应用数据库账号不是表 Owner。
- 不允许应用账号拥有 BYPASSRLS。
- 连接池事务结束后清理上下文。
- 没有 Tenant Context 时默认拒绝访问。
- 后台跨租户任务使用独立的受控数据库角色。
- 对租户隔离进行自动化越权测试。
5.9 数据库交付规范
每个服务的数据库交付必须包含：
1. ER 图。
2. DDL。
3. 索引设计。
4. 数据字典。
5. 初始化数据。
6. Flyway/Liquibase 迁移脚本。
7. RLS 策略。
8. 数据备份与恢复策略。
9. 数据迁移及回滚脚本。
10. 数据库性能测试。
一个重要约束：微服务之间禁止直接跨库读写。 需要其他服务的数据，通过 API、事件或本地只读投影获取，不能通过跨库 SQL 形成隐式耦合。
六、六周研发任务书
6.1 总体研发策略
按照已经确定的并行策略，分成两条主线：
研发主线 A：公共微服务
基础能力建设
IAM、User、Tenant、File、Notification、Audit。

交付重点：服务独立、数据库独立、API 契约统一、身份和租户隔离。
研发主线 B：Agent 管理平台
产品能力建设
Agent Registry、Lifecycle、AEP、DSH Adapter、LangGraph Adapter、AgentOps。

交付重点：Agent 创建、配置、运行、双引擎路由、灰度发布和统一监控。
公共支撑：基础设施及研发效能

K8s、APISIX、PostgreSQL、Redis、Keycloak、Nacos、OpenSearch、Jaeger、CI/CD。
6.2 六周里程碑
周期	核心目标	主要交付
W1	架构与契约冻结	架构图、服务边界、DDL、OpenAPI
W2	基础设施和服务骨架	K8s、Gateway、IAM、Tenant、User
W3	公共服务核心功能	认证、用户、租户、RLS
W4	Agent 主链路打通	Agent 创建、版本、DSH 执行
W5	双引擎和 AgentOps	LangGraph、路由、监控、灰度
W6	集成验收与交付	联调、测试、部署、文档
6.3 W1：架构设计与接口契约
任务	责任领域	交付件	验收标准
总体架构设计	架构师	总体架构图	控制面、运行面、基础设施明确
微服务边界	架构师/后端	服务职责清单	无重复职责、无数据越权
IAM 设计	后端	IAM API、DDL	认证边界明确
Tenant 设计	后端/DBA	Tenant DDL、隔离方案	隔离策略明确
Agent 数据模型	Agent 后端	Agent Definition	引擎解耦
Runtime 协议	Agent 后端	Adapter 接口	DSH/LangGraph 接口统一
数据库规范	DBA/架构师	数据库规范	字段、索引、迁移统一
OpenAPI	全体后端	API 3.1 文档	契约评审通过
W1 关键门禁
未完成数据所有权、租户隔离、接口契约评审的服务，不进入正式功能开发。
6.4 W2：基础设施及微服务骨架
任务	责任领域	交付件	验收标准
K8s 环境	DevOps	开发集群	服务可部署
APISIX	DevOps	Gateway	路由可用
PostgreSQL	DBA	数据库实例	独立数据库创建
Redis	DevOps	Redis 实例	连接及缓存验证
Keycloak	后端/DevOps	IAM 基础认证	OIDC 登录可用
Nacos	DevOps	注册配置中心	服务注册发现
公共微服务骨架	后端	六个服务工程	可启动、健康检查正常
CI/CD	DevOps	Pipeline	自动构建和部署
6.5 W3：公共微服务功能开发
任务	服务	交付件	验收标准
登录与 Token	IAM	认证 API	登录、刷新、注销
用户管理	User	用户 API	增删改查、状态管理
租户管理	Tenant	租户 API	创建、查询、成员管理
租户上下文	Gateway/公共组件	Tenant Context	服务端可信传递
RLS	Tenant/业务数据库	隔离策略	越权访问失败
文件管理	File	上传下载 API	权限校验通过
通知服务	Notification	站内通知	发送及状态查询
审计服务	Audit	审计 API	核心操作有记录
本周完成 IAM、User、Tenant 的核心闭环，File、Notification、Audit 完成首批可调用能力。
6.6 W4：Agent 管理平台核心开发
任务	模块	交付件	验收标准
Agent 创建	Registry	Agent CRUD	可创建和配置
Agent 版本	Registry	Version API	支持版本管理
Agent 发布	Lifecycle	发布接口	发布状态可追踪
DSH 接入	Runtime Adapter	DSH Adapter	运行成功
执行管理	AEP	Execution API	状态完整
流式输出	AEP	SSE	前端可以实时接收
事件采集	AgentOps	Event API	事件关联 Execution
执行记录	AgentOps	Execution DB	查询结果完整
6.7 W5：双引擎、灰度和监控
任务	模块	交付件	验收标准
LangGraph 接入	Runtime Adapter	LangGraph Adapter	独立运行
引擎路由	AEP	Engine Router	可按规则路由
流量灰度	Release Manager	Gray Release	支持用户、租户、比例
故障处理	AEP	Retry/Fallback	符合幂等要求
Metrics	AgentOps	指标体系	指标采集完整
Logs	OpenSearch	日志检索	Execution 可关联日志
Traces	Jaeger	链路追踪	Trace ID 贯穿
Token 成本	AgentOps	Usage API	用量和费用可统计
运营看板	AgentOps	Dashboard	关键指标展示
6.8 W6：系统集成与验收
任务	验收内容	交付件
端到端测试	登录→创建 Agent→发布→运行	E2E 测试报告
租户隔离测试	跨租户读写和查询	安全测试报告
双引擎测试	DSH/LangGraph 切换	引擎兼容报告
灰度测试	规则命中及流量分配	灰度测试报告
故障测试	Runtime 异常、重试、超时	故障测试报告
性能测试	并发、响应耗时、资源消耗	性能报告
部署测试	K8s 部署、重启、恢复	部署手册
研发交付	代码、DDL、API、文档	完整交付包
6.9 六周人员投入建议
以下为建议配置，实际需要根据现有研发人员能力调整。
角色	人数	主要职责
架构师/技术负责人	1	架构、技术决策、评审
后端研发	3	公共微服务
Agent 后端研发	2	AEP、双引擎
前端研发	2	管理平台、运营看板
DevOps/SRE	1	K8s、CI/CD、监控
测试工程师	1	API、集成、安全测试
DBA	0.5	数据模型、SQL、性能
建议投入规模
10.5 人
按全职当量 FTE 估算，约 63 人周。架构师、DBA 可兼职，但必须保证关键评审和交付节点。
6.10 研发责任划分
建议采用以下责任边界：
领域	主责	协作
总体架构	架构师	各研发负责人
IAM/User/Tenant	公共服务负责人	DevOps、测试
File/Notification/Audit	公共服务负责人	前端、测试
Agent Registry/Lifecycle	Agent 后端负责人	前端
DSH/LangGraph	Agent 运行时负责人	DSH POC 研发
AgentOps	Agent 后端负责人	DevOps、测试
K8s/基础设施	DevOps	架构师、DBA
数据库规范	DBA	后端负责人
质量验收	测试负责人	所有研发负责人
七、研发交付物及验收标准
不能只以代码提交作为六周完成标准。需要把系统可用性、数据隔离、双引擎和运营监控纳入验收。
7.1 交付物清单
编号	交付物	责任方	必须交付
D01	总体架构设计	架构师	是
D02	公共微服务详细设计	后端	是
D03	ER 图及数据库 DDL	DBA/后端	是
D04	OpenAPI 3.1	后端	是
D05	微服务代码	后端	是
D06	DSH Adapter	Agent 后端	是
D07	LangGraph Adapter	Agent 后端	是
D08	AgentOps 监控方案	Agent 后端	是
D09	K8s 部署配置	DevOps	是
D10	CI/CD Pipeline	DevOps	是
D11	自动化测试用例	测试	是
D12	六周验收报告	项目负责人	是
7.2 六周验收指标
验收维度	验收目标
微服务	六个公共服务完成首批可用能力
身份认证	登录、刷新、注销完整闭环
租户隔离	跨租户越权测试全部拦截
Agent 管理	创建、配置、版本、发布可用
DSH	至少一个完整执行闭环
LangGraph	至少一个完整执行闭环
引擎路由	支持按租户、用户和比例灰度
SSE	支持流式输出
AgentOps	运行状态、日志、Trace、Token 可观测
部署	所有首期服务可通过 K8s 部署
自动化测试	核心接口和 E2E 测试通过
文档	DDL、API、部署及运维文档齐全
其中，具体并发量、P95 延迟、服务 SLA 等指标需要在 W1 根据目标部署规模和业务负载形成性能基线，不能在缺少容量模型时直接承诺数值。
八、关键技术决策及风险控制
这一部分建议作为架构评审的决策记录，避免研发过程中反复讨论已经确定的问题。
8.1 技术决策表
决策事项	最终建议	决策状态
整体架构	微服务架构	确定
容器部署	Docker + K8s	确定
双引擎	DSH + LangGraph	确定
公共微服务	六个独立服务	确定
数据库	PostgreSQL	确定
缓存	Redis	确定
API Gateway	APISIX	确定
身份认证	Keycloak + IAM 门面	确定
服务配置	Nacos	确定
租户隔离	共享库 + RLS，按需升级	确定
日志	OpenSearch	建议确定
链路追踪	Jaeger	建议确定
指标	Prometheus	确定
消息队列	首期不部署 Kafka	确定
事件机制	Transactional Outbox	确定
工作流引擎	Temporal 暂缓	确定
复杂授权	OpenFGA 暂缓	确定
8.2 还需要解决的五项问题
虽然总体架构可以进入研发，但以下问题不能忽略。
风险	可能影响	建议解决时间
开源许可证合规	商业发行及 SaaS 合规风险	W1
DSH 运行时隔离	多租户之间执行资源互相影响	W1-W2
Agent 会话状态迁移	双引擎切换后会话不一致	W2-W3
Token 成本准确性	运营账单和成本分析偏差	W3-W5
RLS 与连接池安全	跨租户数据泄露	W2-W3
特别补充许可证问题：

本次 OpenSearch + Jaeger 方案解决了原来 Loki、Tempo 的许可证顾虑，但不能据此认为整个平台所有依赖都已完成商用合规审核。

例如：
- Grafana OSS 仍需处理 AGPLv3 合规问题。
- DSH 的自身许可证及其依赖组件需要逐项确认。
- LangGraph、模型 SDK、MCP Server 和第三方 Skill 也需要纳入软件物料清单（SBOM）。
- Keycloak、Nacos、Redis 等也需要针对实际采用的版本、发行包和插件进行许可证核查。
建议建立依赖许可证台账：
组件	版本	许可证	商用结论	审核人
OpenSearch	待锁定	Apache 2.0	可商用	待审核
Jaeger	待锁定	Apache 2.0	可商用	待审核
Grafana	待锁定	AGPLv3	待决策	待审核
DSH	待锁定	待核实	待决策	待审核
LangGraph	待锁定	MIT（核心库）	核心库可商用，依赖另审	待审核
许可证结论需要覆盖具体版本和所有实际使用的子组件，而不是只看项目主页的许可证标签。
九、研发工程目录规范
建议从第一周就统一代码仓库组织方式。
agent-platform/
│
├── frontend/
│   ├── admin-console/
│   └── agentops-console/
│
├── services/
│   ├── iam-service/
│   ├── user-service/
│   ├── tenant-service/
│   ├── file-service/
│   ├── notification-service/
│   ├── audit-service/
│   │
│   ├── agent-registry-service/
│   ├── agent-lifecycle-service/
│   ├── agent-execution-service/
│   ├── agentops-service/
│   └── release-manager-service/
│
├── runtimes/
│   ├── dsh-adapter/
│   └── langgraph-adapter/
│
├── shared/
│   ├── auth-sdk/
│   ├── tenant-sdk/
│   ├── trace-sdk/
│   ├── event-sdk/
│   └── api-contracts/
│
├── infrastructure/
│   ├── docker/
│   ├── kubernetes/
│   ├── helm/
│   ├── apisix/
│   ├── keycloak/
│   ├── nacos/
│   ├── postgres/
│   ├── redis/
│   ├── opensearch/
│   ├── jaeger/
│   └── prometheus/
│
├── database/
│   ├── iam/
│   ├── user/
│   ├── tenant/
│   ├── file/
│   ├── notification/
│   ├── audit/
│   ├── agent-registry/
│   └── agentops/
│
├── docs/
│   ├── architecture/
│   ├── api/
│   ├── database/
│   ├── deployment/
│   ├── security/
│   └── testing/
│
└── tests/
    ├── unit/
    ├── integration/
    ├── e2e/
    ├── performance/
    └── security/
这里的目录是逻辑组织建议，不意味着所有服务必须放在同一个 Git 仓库。后续可以按团队和独立发布要求拆分仓库。
十、最终建议：六周内必须守住的交付边界
我建议不要把六周目标定义为完成一个功能齐全的 Agent 平台，而是定义为完成一个具备扩展能力的基础平台版本。
V1.0 必须完成
1. 公共服务可复用
   
   IAM、User、Tenant、File、Notification、Audit 具备独立服务、独立数据及标准 API。
2. 多租户安全闭环
   
   租户身份传递、服务端校验、RLS、跨租户隔离测试全部完成。
3. Agent 全生命周期闭环
   
   Agent 创建、配置、版本、发布、运行、查询。
4. 双引擎统一执行
   
   DSH 和 LangGraph 能通过统一 Adapter 接入，支持流量灰度。
5. AgentOps 基础能力
   
   执行状态、日志、Trace、Token、成本及基础运营分析。
6. 部署与研发体系
   
   K8s 部署、CI/CD、自动化测试、数据库迁移及基础运维文档。
V1.0 暂不纳入
- Kafka 集群及复杂事件总线。
- Temporal 分布式工作流。
- OpenFGA 复杂关系权限。
- 自动化多租户数据库分片。
- 完整计费结算系统。
- 全量 Skill 市场和插件市场。
- 完整的企业级多区域容灾体系。
十一、项目推进时的关键管理节点
从项目管理角度，我建议设置四个技术检查点：
检查点	时间	核心检视问题
AR1 架构评审	W1	服务边界、数据权属、租户隔离是否正确
AR2 基础能力评审	W3	公共微服务是否可以独立使用
AR3 核心集成评审	W5	双引擎、灰度、监控是否打通
AR4 发布评审	W6	安全、质量、部署和交付是否达标
最终判断标准：

不要只看六周内开发了多少个微服务、多少个 API，而要检视：
1. 公共微服务是否真正可以被其他业务系统独立复用？
2. Agent 平台是否真正实现了引擎解耦，而不是把 DSH 的能力重新包装了一层？
3. 租户隔离是否从 API 一直落实到数据库？
4. AgentOps 是否真正能够解释一次 Agent 执行发生了什么、消耗了多少资源、产生了多少成本？
5. 整套平台是否能够独立部署、升级和运维？
这五项决定了最终交付的是一个真正可演进的 Agent 管理平台，还是一个暂时能够运行的 DSH 管理外壳。
建议下一步进入研发交付深化阶段：

在上述设计基线之上，下一批最重要的交付件是把核心数据库和接口真正落到可直接导入研发工程的文件中，尤其是：
- 六个公共微服务的完整 DDL、索引、初始化数据及 RLS 脚本。
- Agent Registry、Lifecycle、AEP、AgentOps 的完整 DDL。
- 全量 OpenAPI 3.1 YAML。
- DSH/LangGraph Adapter 的 Python/Java 工程骨架及接口实现。
- K8s Helm Chart、ConfigMap、Secret、Ingress 和部署配置。
- 六周研发任务拆分到具体模块、责任人、前后置依赖及验收用例。
这样才能从架构设计正式转入可执行的研发任务，而不是让研发团队再自行补充关键设计。

DSH Developer Preview 无 POC 验证窗口	🔴 高	W4 交付	W1 立即加 Spike	
2	Grafana OSS AGPLv3 决策未完成	🔴 高	商业合规	W1 必须决策
3	RLS + 连接池安全集成细节缺失	🔴 高	数据安全	W2~W3
4	agent_event 高频写入性能风险	🔴 高	生产稳定性	W1 DDL 阶段
5	iam_session 双重状态问题	🟡 中	安全	W1 决策
6	User ID 与 Keycloak Sub 混用风险	🟡 中	数据一致性	W1 规范
7	agent_release 灰度规则存储缺失	🟡 中	灰度功能	W2 设计
8	Outbox Worker 设计缺失	🟡 中	事件可靠性	W2
9	DevOps 单点风险	🟡 中	W2 交付	立即调整
10	engine_config 无版本化	🟢 低	升级风险	W1 DDL 中加
11	Mono-repo CI 触发策略	🟢 低	研发效率	W1 配置
12	性能基线未定义	🟢 低	W6 验收	W1 定义
思考了 13s
这 12 项风险识别得比较完整，已经覆盖了 Agent 平台六周研发中最容易影响交付的几个方面：技术可行性、商业合规、数据安全、性能、架构一致性和研发资源保障。

我的建议是：不要仅把它们作为风险清单记录，而是正式纳入《Agent 管理平台六周研发风险及技术决策跟踪表》，增加三个管理维度：
1. 风险应对措施：具体要做什么。
2. 关闭标准：什么结果才算风险真正关闭。
3. 责任角色：由谁负责推进和决策。
下面是修订后的版本。
Agent 管理平台研发风险及技术决策跟踪表 V1.1
一、风险总览
4
高风险

需要立即干预
5
中风险

需要专项跟踪
3
低风险

纳入计划管理
ID	风险项	等级	影响领域	计划关闭时间
1	DSH Developer Preview 无 POC 验证窗口	高	W4交付	W1
2	Grafana OSS AGPLv3 决策未完成	高	商业合规	W1
3	RLS + 连接池安全集成细节缺失	高	数据安全	W2-W3
4	agent_event 高频写入性能风险	高	生产稳定性	W1
5	iam_session 双重状态问题	中	身份安全	W1
6	User ID 与 Keycloak Sub 混用风险	中	数据一致性	W1
7	agent_release 灰度规则存储缺失	中	灰度功能	W2
8	Outbox Worker 设计缺失	中	事件可靠性	W2
9	DevOps 单点风险	中	W2交付	立即调整
10	engine_config 无版本化	低	升级风险	W1
11	Mono-repo CI 触发策略缺失	低	研发效率	W1
12	性能基线未定义	低	W6验收	W1
二、逐项风险应对及关闭标准
P0：四项高风险，必须优先处理
R01：DSH Developer Preview 无 POC 验证窗口
最高优先级
风险分析：

DSH 是 Agent 平台首期的重点引擎，但 Developer Preview 尚未完成独立 POC 验证。如果直接按照 W4 接入计划推进，可能出现：
- 核心 API 不稳定或不完整。
- 执行生命周期无法适配统一 Runtime 协议。
- 会话状态、工具调用和流式输出存在兼容问题。
- 引擎版本升级造成适配层返工。
- 六周研发计划被引擎自身问题拖延。
应对措施：
时间	具体行动	交付件
W1 Day1	确认 DSH Developer Preview 版本及可获取性	版本确认记录
W1 Day1-2	完成独立环境部署	POC 环境
W1 Day2-3	验证 Agent 创建、执行、流式输出	POC 测试报告
W1 Day3-4	验证工具调用、异常处理、执行状态	兼容性清单
W1 Day5	做出 Go/No-Go 决策	技术决策记录
POC 必须验证的核心能力：
- Agent 创建和配置。
- Agent 执行和结果获取。
- SSE 流式输出。
- Tool/MCP 调用。
- 会话及上下文管理。
- 执行取消和超时。
- 异常处理及执行状态查询。
- Token 使用量采集。
关闭标准：
1. 至少完成一个真实 Agent 的端到端运行。
2. 统一 Runtime Adapter 的核心接口可以落地。
3. 明确不支持的功能和限制。
4. 明确后续版本升级兼容策略。
5. POC 通过技术负责人评审。
特别建议： W1 必须形成双路线决策。
- Go：继续 DSH 作为首期主要引擎。
- No-Go：使用已经验证的 LangGraph Runtime 保证首期运行链路，DSH 保留独立适配，不阻塞其他模块。
不能让 DSH 的验证结果成为整个平台 W2-W6 研发的单点前置条件。
R02：Grafana OSS AGPLv3 商业合规决策未完成

风险分析：

平台后续可能采用 SaaS、私有化部署和混合部署。Grafana OSS 的 AGPLv3 许可需要纳入商业交付合规审查。

应对措施：
方案	实施方式	适用情况
A	保留 Grafana OSS	完成 AGPLv3 合规评估
B	采购 Grafana Enterprise 商业授权	需要官方商业支持及相应功能
C	自研运营看板，使用 Prometheus API	需要完全掌控前端产品体验
D	更换其他可接受许可证的看板组件	需要重新评估功能及维护成本
我的建议：

短期先不要因为许可证问题阻塞监控系统开发。

采用接口解耦策略：
AgentOps Backend
       │
       ▼
Monitoring API
       │
       ▼
Prometheus
       │
       ▼
Dashboard Adapter
       │
       ├── Grafana
       ├── Enterprise Dashboard
       └── Custom Dashboard
关闭标准：
- 明确 OSS 使用是否满足企业商业合规要求。
- 明确 SaaS、私有化分发的授权边界。
- 确定最终看板方案。
- 完成许可证台账登记。
R03：RLS + 连接池安全集成细节缺失

风险分析：

这是平台最重要的数据安全风险之一。

PostgreSQL RLS 本身不能自动保证租户隔离。如果使用连接池时没有正确处理 Tenant Context，可能产生跨租户数据访问。

应对措施：

必须统一实现 Tenant Context SDK。
Request
   │
   ▼
JWT Validation
   │
   ▼
Extract Trusted Tenant Context
   │
   ▼
Database Transaction
   │
   ├── BEGIN
   ├── SET LOCAL app.tenant_id
   ├── Execute SQL
   └── COMMIT / ROLLBACK
           │
           ▼
     Context Automatically Reset
重点技术要求：
检查项	要求
Tenant 来源	可信身份上下文
SQL Context	使用 SET LOCAL
事务管理	Tenant Context 与业务事务绑定
连接池	验证连接复用场景
异常回滚	回滚后不能遗留 Tenant Context
RLS	默认拒绝未授权访问
数据库权限	应用账号不能绕过 RLS
后台任务	使用明确授权的系统身份
特别注意：如果采用 PgBouncer Transaction Pooling，必须验证 SET LOCAL 与事务边界的行为，禁止依赖连接级 SET 保存租户上下文。

关闭标准：
- 同一数据库连接连续处理两个不同租户请求，数据不串租户。
- 无 Tenant Context 请求被拒绝。
- 事务异常回滚后上下文不残留。
- 跨租户读写自动化测试通过。
- 连接池并发测试通过。
R04：agent_event 高频写入性能风险

风险分析：

Agent 执行过程中会产生大量事件：
- LLM 调用事件。
- Token Usage。
- Tool 调用事件。
- Workflow Node 状态。
- Execution 状态变更。
- SSE Stream 相关事件。
如果所有事件都直接写入 PostgreSQL 普通业务表，可能造成：
- 数据库写入压力过高。
- 索引膨胀。
- 查询和写入相互影响。
- 历史数据增长过快。
- AgentOps 看板查询延迟。
应对措施：

建议将事件分为两类：
类型	处理策略
关键事件	持久化，确保不丢失
高频过程事件	批量写入，支持采样及生命周期管理
建议调整数据模型：
agent_execution
       │
       ├── 关键状态变更
       │       └── PostgreSQL
       │
       ├── Token Usage
       │       └── agent_usage_record
       │
       └── 高频运行事件
               └── agent_event
                       │
                       ├── Batch Insert
                       ├── Partition
                       └── Retention
数据库设计建议：
1. agent_event 按时间分区。
2. 使用批量插入，避免单事件单 SQL。
3. 只保留必要索引。
4. 对大字段 Payload 设置大小限制。
5. 事件表与执行主表分离。
6. 设计历史数据归档及清理机制。
7. 高频事件不承担关键业务状态的唯一存储职责。
首期可以采用 PostgreSQL 原生 RANGE 分区，不必为了事件写入提前引入 Kafka。

关闭标准：
- 完成事件量和并发量预估。
- 完成分区及索引设计。
- 完成批量写入测试。
- 完成历史数据保留策略。
- 在 W1 形成可执行的性能测试基线。
P1：五项中风险，必须在对应研发周关闭
ID	风险	应对措施	关闭标准
R05	iam_session 双重状态	Keycloak 作为认证会话权威源；平台只保留业务侧必要会话映射，不复制 Refresh Token 状态	明确唯一状态源及注销、踢出机制
R06	User ID 与 Keycloak Sub 混用	内部统一 UUID 作为 user_id，Keycloak sub 仅作为外部身份标识，通过映射表关联	全部 API、数据库及 SDK 使用统一 ID 规范
R07	agent_release 灰度规则存储缺失	增加 release_rule 表，支持租户、用户、比例及版本规则	可配置、可查询、可回滚
R08	Outbox Worker 设计缺失	增加扫描、批量获取、发布、重试、幂等、死信及监控	事件可可靠投递，重复消费不产生重复业务结果
R09	DevOps 单点风险	指定备份人员，沉淀部署文档，基础设施配置纳入版本管理	至少两人能够独立完成部署、恢复和故障排查
这里有两个特别值得调整的技术细节。

R05：iam_session

建议以 Keycloak 为唯一认证状态权威源。

平台不应再独立维护一套与 Keycloak 完全重复的 Refresh Token 生命周期。

平台如果需要业务会话，可以维护：
platform_session
├── id
├── user_id
├── keycloak_sub
├── app_id
├── tenant_id
├── session_status
├── last_active_at
└── created_at
该表用于业务侧会话管理，不存储第二份 Refresh Token 权威状态。

R07：agent_release

建议补充灰度规则表，而不是把所有规则简单堆积在 release_config JSONB 中。
CREATE TABLE agent_release_rule (
    id UUID PRIMARY KEY,
    tenant_id UUID NOT NULL,
    release_id UUID NOT NULL,
    rule_type VARCHAR(32) NOT NULL,
    rule_config JSONB NOT NULL,
    priority INTEGER NOT NULL DEFAULT 100,
    enabled BOOLEAN NOT NULL DEFAULT TRUE,
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW()
);
规则类型：
- TENANT：指定租户。
- USER：指定用户。
- PERCENTAGE：百分比。
- VERSION：指定版本。
- DEFAULT：默认路由。
注意：灰度规则应支持版本快照和发布回滚，不能因修改规则而改变历史发布记录的含义。
P2：三项低风险，纳入研发规范
ID	风险	应对措施	关闭标准
R10	engine_config 无版本化	增加 config_schema_version、engine_version，已发布配置不可原地修改	配置可识别版本、支持迁移
R11	Mono-repo CI 触发策略缺失	配置目录变更检测、依赖影响分析、共享库变更联动构建	独立服务按需构建，公共库变更触发关联测试
R12	性能基线未定义	W1 定义并发、请求量、数据规模和延迟目标	W6 有量化性能验收报告
R10 建议修改：
ALTER TABLE agent_version
ADD COLUMN engine_config_schema_version VARCHAR(32)
    NOT NULL DEFAULT 'v1';

ALTER TABLE agent_version
ADD COLUMN platform_config_schema_version VARCHAR(32)
    NOT NULL DEFAULT 'v1';
配置版本必须与 Agent Version 绑定，不能只依赖引擎版本号。

R11 建议 CI 采用以下策略：
代码提交
   │
   ▼
识别变更目录
   │
   ├── services/iam-service
   │       └── IAM Pipeline
   │
   ├── services/tenant-service
   │       └── Tenant Pipeline
   │
   ├── runtimes/dsh-adapter
   │       └── DSH Pipeline
   │
   └── shared/
           └── 关联服务构建 + 集成测试
共享组件变更不能只构建共享库，还必须触发受影响服务的兼容性测试。
三、W1-W6 风险关闭计划
这是建议放入项目周计划的执行版本。
风险	W1	W2	W3	W4	W5	W6
R01 DSH POC	关闭门禁					
R02 Grafana 合规	决策					
R03 RLS安全	方案	开发	测试关闭			
R04 Event性能	DDL设计	开发	压测			
R05 Session	决策					
R06 User ID	规范	实施	验证			
R07 Release Rule		设计	开发	测试		
R08 Outbox		设计	开发	测试		
R09 DevOps	人员备份	验证				
R10 Config Version	DDL	开发				
R11 CI Strategy	配置	验证				
R12 性能基线	定义					验收
四、建议新增三个研发门禁
原来的六周计划主要是按任务和交付件管理。加入这批风险后，建议再增加三个技术门禁。
Gate 1：W1 技术可行性门禁
最高优先级
- DSH POC Go/No-Go。
- 开源许可证决策。
- 数据库设计及高频事件设计。
- User ID、Keycloak Sub 统一规范。
- 性能基线定义。
  
  不通过：调整引擎路线或交付范围，不得直接进入依赖该决策的开发。
Gate 2：W3 安全及公共能力门禁
关键门禁
- IAM/User/Tenant 核心能力可用。
- RLS + 连接池安全验证通过。
- Outbox 机制完成。
- 公共服务独立部署及调用通过。
  
  不通过：优先处理安全和基础能力，不进入大规模业务集成。
Gate 3：W6 系统交付门禁
发布门禁
- DSH/LangGraph 双引擎运行。
- 灰度发布和回滚验证。
- AgentOps 指标、日志和成本完整。
- 安全、性能、部署及自动化测试通过。
  
  不通过：明确遗留风险、责任人和整改时间，不以代码完成率代替交付验收。
五、建议增加风险责任人机制
目前这 12 项风险还缺少一个关键字段：责任人。

建议采用以下责任划分：
责任角色	主要负责风险
技术架构负责人	R01、R05、R06、R10
DevOps/SRE 负责人	R02、R09、R11
数据库负责人	R03、R04
Agent 后端负责人	R07、R08、R12
测试负责人	R01、R03、R04、R12
项目经理	风险跟踪、依赖协调、门禁组织、升级决策
责任人应落实到具体个人，不能只填写部门。
六、最终管理建议
我认为这里面有三个风险值得项目经理重点盯住：

第一，R01 DSH POC 是六周计划的关键路径风险。

这是技术不确定性，不是普通开发任务。必须 W1 验证，不能等到 W4 才发现核心引擎不满足需求。

第二，R03 RLS 是平台的基础安全风险。

多租户隔离一旦在公共 SDK、数据库连接池和服务调用链路中设计错误，后续改造成本非常高。建议在 W3 前完成安全验证。

第三，R09 DevOps 单点是交付保障风险。

10.5 人的研发配置中，DevOps 只有一人。即使其他研发任务全部按期完成，如果没有第二人能够完成集群部署、配置、故障恢复，最终仍可能无法按期交付。

我的建议是立即安排一名后端或 SRE 作为 DevOps Backup，并在 W2 进行一次独立部署演练。

最终项目管理原则：风险不是有了应对措施就算关闭，而是必须有验证结果、有交付证据、有责任人。

这份风险表建议直接作为六周研发任务书的附件，每周项目例会更新风险等级、当前状态、下一步计划和关闭证据。