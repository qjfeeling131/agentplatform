要实现“平台建设一次，业务接入多次”，需要把项目目标从“三个中心功能建设完成”，进一步升级为“公共交易平台产品化”。

核心区别是：
- 传统项目交付： 商品、订单、支付接口开发完成，业务方逐个对接，平台团队逐个协助。
- 平台化交付： 统一接入标准、统一技术组件、统一运营管理、统一交易流程、统一运维体系。新业务通过配置、SDK 和标准流程即可接入，原则上不需要修改三个中心的核心代码。
因此，原验收方案还需要增加一组平台级建设内容：公共能力、开发者接入体系、标准化 SDK、配置化管理、运营管理、自动化验收、平台治理和生态扩展能力。

下面作为原《联合验收说明书》的增补章节，纳入正式建设范围，并将每项工作明确到交付物和验收标准。
商品中心、订单中心、支付中心联合验收说明书
增补章节：公共交易平台产品化及多业务接入能力建设方案
版本： V1.1
建设主题： 平台建设一次，业务接入多次
适用对象： 平台产品、商品中心、订单中心、支付中心、架构、研发、测试、SRE 及业务接入团队
十六、平台产品化建设总体目标
16.1 建设目标
商品中心、订单中心、支付中心不应仅仅作为三个独立的微服务交付，而应形成统一的公共交易服务平台。

平台需要具备以下特征：
1. 标准化： 统一 API、数据模型、错误码、状态机、事件和接入规范。
2. 组件化： 将认证、幂等、签名、支付渠道、消息、审计等公共能力沉淀为可复用组件。
3. 配置化： 新业务接入尽量通过 Tenant、App、商品授权、渠道和业务参数配置完成。
4. 自助化： 业务方可以自主申请应用、查看接口文档、获取 SDK、配置回调和进行联调。
5. 自动化： 提供标准测试用例、Mock 环境、自动化验收和发布检查。
6. 可运营： 能够统一管理租户、应用、交易、支付渠道、服务用量及异常。
7. 可扩展： 后续增加新业务、新支付渠道、新商品类型时，不需要大规模修改现有核心服务。
16.2 平台建设完成后的目标形态
flowchart TB
    subgraph APP["业务接入层"]
        A1["业务应用 A"]
        A2["业务应用 B"]
        A3["业务应用 C"]
        A4["外部合作伙伴"]
    end

    subgraph PORTAL["开发者与接入平台"]
        D1["应用注册与凭证管理"]
        D2["API 文档与 SDK"]
        D3["Sandbox / Mock"]
        D4["接入向导与自动验收"]
    end

    subgraph GATEWAY["公共接入基础设施"]
        G1["API Gateway"]
        G2["IAM / Tenant / App"]
        G3["限流 / 幂等 / 签名"]
        G4["审计 / API 版本管理"]
    end

    subgraph TRADE["公共交易服务平台"]
        T1["商品中心"]
        T2["订单中心"]
        T3["支付中心"]
        T4["统一事件与通知"]
    end

    subgraph OPS["平台运营管理"]
        O1["租户与应用运营"]
        O2["交易运营"]
        O3["支付渠道管理"]
        O4["监控 / 告警 / 对账"]
    end

    APP --> PORTAL
    APP --> GATEWAY
    PORTAL --> GATEWAY
    GATEWAY --> TRADE
    TRADE --> OPS
业务系统只需要接入统一入口，不需要了解商品、订单、支付三个中心内部的复杂实现。
16.3 平台化建设验收目标
目标	验收标准
多业务接入	支持多个独立 Tenant、App 接入
接入标准统一	使用统一 OpenAPI、认证、错误码和幂等规范
SDK 复用	提供可复用 Java SDK 和接入示例
配置化接入	新应用通过配置完成权限、渠道、商品授权
环境自助联调	提供 Sandbox、测试账号和模拟支付
自动化验收	提供可重复执行的端到端测试集
交易统一管理	可以跨商品、订单、支付查询完整交易链路
服务可运营	支持应用用量、交易成功率、支付成功率及异常分析
版本可演进	支持 API 版本兼容、灰度和废弃管理
十七、公共平台基础能力建设
三个中心之外，需要建设统一的平台公共能力。建议采用独立公共微服务或公共基础组件的方式实现，避免每个业务中心重复建设。
17.1 公共能力建设清单
编号	能力模块	核心功能	建设方式	优先级
C-001	IAM 服务	用户、应用身份、认证及权限	公共微服务	P0
C-002	Tenant 服务	租户管理、租户隔离、租户状态	公共微服务	P0
C-003	App 服务	应用注册、应用凭证、应用配置	公共微服务	P0
C-004	API Gateway	统一入口、路由、限流、认证	基础设施	P0
C-005	API 签名	请求签名、验签、时间戳、防重放	公共组件	P0
C-006	Idempotency	请求幂等、重复请求识别	公共组件	P0
C-007	Notification	回调、通知、重试、通知记录	公共微服务	P0
C-008	Audit	操作审计、交易审计、安全审计	公共微服务或组件	P0
C-009	File 服务	商品媒体及业务文件管理	公共微服务	P1
C-010	Config 服务	业务配置、渠道配置、功能开关	公共能力	P1
C-011	Event 服务	事件规范、发布和消费治理	公共基础设施	P0
C-012	Observability	日志、指标、链路追踪	公共基础设施	P0
关键设计要求
1. IAM / Tenant / App 必须统一

所有业务应用通过统一身份体系接入。

需要支持：
- Tenant 创建、启用、停用。
- App 创建、启用、停用。
- Client ID 和凭证管理。
- 应用密钥轮换。
- API 权限授权。
- 环境级别隔离。
- IP 白名单及安全策略。
- 应用调用记录。
不能由商品、订单、支付三个中心分别维护一套应用身份。

2. 统一幂等组件

需要统一定义：
- 幂等键格式。
- 幂等键作用域。
- 幂等记录有效期。
- 重复请求响应规则。
- 请求处理中状态。
- 请求结果回放规则。
注意：公共幂等组件负责统一规范和基础能力，但订单、支付、退款等领域操作仍必须在各自数据库事务中保证业务幂等，不能仅依赖一个独立 Redis 锁。

3. 统一通知服务

需要支持：
- HTTP Webhook。
- 支付结果通知。
- 退款结果通知。
- 订单状态变更通知。
- 通知签名及验签。
- 通知失败重试。
- 通知记录查询。
- 通知手动重放。
- 通知死信及异常告警。
通知重放必须经过权限校验，并保留操作审计。
十八、开发者接入平台建设
这是实现多业务快速接入的关键产品能力。

建议建设独立的 Developer Portal，不要求首期复杂，但必须提供业务接入所需的完整工具链。
18.1 开发者平台功能模块
模块	功能	业务价值
开发者注册	接入团队及人员管理	统一接入主体
应用管理	创建和管理 App	业务应用独立接入
凭证管理	Client ID、Secret、轮换	安全认证
API 文档	在线查看、搜索、调试	降低开发成本
SDK 下载	Java SDK 等	减少重复开发
Sandbox	测试环境及测试数据	快速联调
Mock 支付	模拟支付及退款结果	不依赖真实支付渠道
Webhook 管理	配置回调地址、测试回调	统一通知接入
接入任务	展示接入步骤及进度	接入过程可管理
API 监控	查看调用量、成功率、错误码	业务自助排查
版本公告	API 变更及兼容说明	降低升级风险
18.2 业务接入自助流程
flowchart TD
    A["业务方登录 Developer Portal"]
    B["创建 Tenant / App"]
    C["申请 API 权限"]
    D["平台审批及授权"]
    E["获取 SDK / OpenAPI"]
    F["获取 Sandbox 凭证"]
    G["配置回调地址"]
    H["运行标准测试集"]
    I{"自动验收通过？"}
    J["修复接入问题"]
    K["申请 UAT"]
    L["生产权限审批"]
    M["生产凭证及配置下发"]
    N["正式接入"]

    A --> B --> C --> D --> E --> F --> G --> H --> I
    I -- 否 --> J --> H
    I -- 是 --> K --> L --> M --> N
验收要求
- 业务方能够独立创建应用申请。
- 平台管理员能够审批权限。
- 业务方能够获取对应环境的接入凭证。
- 能够查看 API 文档和调用示例。
- 能够配置及验证回调。
- 能够执行自动化接入测试。
- 生产凭证必须经过审批后发放。
十九、统一 SDK 与接入工具包建设
19.1 SDK 建设目标
SDK 是公共平台向业务系统提供的标准接入工具。

首期建议优先建设 Java 21 SDK，后续根据业务接入需求扩展其他语言。
SDK 模块规划
建议项目名称：

trade-platform-sdk-java

工程结构：
trade-platform-sdk-java/
├── trade-sdk-core/
│   ├── authentication/
│   ├── signing/
│   ├── idempotency/
│   ├── http/
│   ├── retry/
│   ├── exception/
│   └── tracing/
│
├── trade-sdk-product/
│   ├── ProductClient
│   ├── SkuClient
│   └── PricingClient
│
├── trade-sdk-order/
│   ├── OrderClient
│   └── OrderQueryClient
│
├── trade-sdk-payment/
│   ├── PaymentClient
│   ├── RefundClient
│   └── PaymentQueryClient
│
├── trade-sdk-notification/
│   ├── WebhookVerifier
│   └── NotificationHandler
│
├── trade-sdk-spring-boot-starter/
│
├── trade-sdk-examples/
│
└── docs/
19.2 SDK 必须具备的功能
功能	验收要求
认证	自动生成认证请求
签名	自动签名及时间戳处理
HTTP 请求	统一连接池及超时配置
幂等	支持业务方传入幂等键
Trace	自动传递 trace_id
重试	仅对明确安全的请求执行自动重试
错误处理	统一异常类型及错误码
日志	不输出 Secret、支付凭证等敏感信息
回调验签	提供标准验签工具
API 兼容	SDK 版本与 API 版本对应
特别注意
SDK 不得对所有 POST 请求无条件自动重试。

尤其是支付、退款等操作，超时后应查询原业务请求结果，不能简单重新发起交易。
19.3 SDK 交付物
1. Java SDK 源码。
2. Maven 发布包。
3. Spring Boot Starter。
4. 商品查询示例。
5. 报价示例。
6. 创建订单示例。
7. 发起支付示例。
8. 支付回调验签示例。
9. 退款示例。
10. 错误码处理示例。
11. SDK 使用说明。
12. SDK 版本升级说明。
19.4 接入示例工程
建议另外提供一个可运行的业务接入示例工程：

trade-platform-integration-demo

该工程模拟一个独立业务应用，完成：
- 应用认证。
- 商品查询。
- 获取报价。
- 创建订单。
- 发起支付。
- 接收支付通知。
- 查询订单。
- 发起退款。
- 查询退款结果。
验收标准：新开发人员只需配置应用凭证和环境地址，按照 README 操作，即可在 Sandbox 完成一笔完整交易。
二十、统一 API 与事件契约治理
平台后续接入的业务系统会不断增加，因此 API 契约必须成为正式管理资产。
20.1 API 规范统一
需要制定统一规范：
规范项	统一要求
API 路径	统一 /api/v1/...
数据格式	JSON
时间	ISO 8601 / UTC
金额	最小货币单位整数
主键	UUIDv7
分页	统一分页模型
错误码	统一错误码结构
Trace	统一 trace_id
幂等	统一 Idempotency-Key
认证	统一 IAM 认证机制
版本	明确 API 兼容策略
20.2 API 生命周期管理
需要支持：
DESIGN
  ↓
REVIEW
  ↓
RELEASED
  ↓
DEPRECATED
  ↓
RETIRED
管理要求：
1. API 发布前必须经过契约评审。
2. API 变更必须进行兼容性检查。
3. 破坏性变更必须升级主版本或通过明确的新版本路径提供。
4. 废弃接口必须提前通知业务接入方。
5. API 版本需要有明确的维护周期。
6. 需要提供调用方版本使用情况统计。
20.3 事件契约统一
建立统一事件规范：
- Event ID。
- Event Type。
- Source。
- Tenant ID。
- App ID。
- Aggregate ID。
- Aggregate Version。
- Occurred At。
- Trace ID。
- Payload Version。
核心事件至少包括：
事件	生产方	消费方
ProductPublished	商品中心	订单中心、搜索等
ProductOffShelf	商品中心	搜索、业务应用等
PriceRulePublished	商品中心	相关缓存及业务服务
OrderCreated	订单中心	支付中心、业务应用
OrderCancelled	订单中心	支付中心、业务应用
PaymentSucceeded	支付中心	订单中心
PaymentFailed	支付中心	订单中心
RefundSucceeded	支付中心	订单中心
RefundFailed	支付中心	订单中心
事件治理要求：
- 事件 Schema 必须版本化。
- 消费方必须幂等。
- 消息重复投递不产生重复业务结果。
- 事件失败必须支持重试及异常追踪。
- 重要业务事件必须能够关联原始交易。
二十一、配置化接入与平台运营后台
21.1 平台管理后台规划
建议建设统一运营管理后台，而不是分别进入三个中心维护业务配置。

主要菜单：
公共交易平台
├── 平台总览
├── 租户管理
│   ├── 租户列表
│   └── 租户权限
├── 应用管理
│   ├── 应用列表
│   ├── 应用凭证
│   └── API 权限
├── 商品运营
│   ├── 商品管理
│   ├── SKU 管理
│   ├── 价格管理
│   └── 商品授权
├── 订单运营
│   ├── 订单查询
│   ├── 订单详情
│   └── 订单异常
├── 支付运营
│   ├── 支付单查询
│   ├── 渠道管理
│   ├── 退款管理
│   └── 支付异常
├── 接入管理
│   ├── 接入申请
│   ├── 回调管理
│   ├── SDK 管理
│   └── 接入验收
├── 平台监控
│   ├── API 调用监控
│   ├── 交易监控
│   ├── 消息监控
│   └── 告警管理
└── 系统管理
    ├── 用户及角色
    ├── 操作审计
    └── 系统配置
21.2 配置化接入能力
新增业务应用时，优先通过配置完成以下事项：
配置项	配置内容
Tenant	所属租户
App	应用身份
API Scope	允许调用的接口
Product Grant	可访问商品范围
Channel Grant	可使用支付渠道
Callback	回调地址及事件类型
Rate Limit	调用频率限制
Security Policy	IP、签名及安全策略
Notification Policy	通知策略
Environment	DEV、SIT、UAT、PROD 环境配置
重要原则
不能将业务差异全部通过代码硬编码。

业务方之间的商品范围、渠道权限、回调地址、限流规则等差异，尽可能通过配置实现。

但涉及资金、订单状态、权限边界的业务规则，必须在平台服务端强校验，不能只依赖客户端配置。
二十二、支付渠道平台化建设
支付中心必须从“支持某一个支付渠道”演进为“可扩展的支付渠道接入平台”。
22.1 支付渠道抽象
采用统一 Payment Adapter 机制：
flowchart TB
    A["业务应用"]
    B["支付中心"]
    C["统一 Payment Adapter"]
    D["渠道 A Adapter"]
    E["渠道 B Adapter"]
    F["渠道 C Adapter"]
    G["渠道 A"]
    H["渠道 B"]
    I["渠道 C"]

    A --> B --> C
    C --> D --> G
    C --> E --> H
    C --> F --> I
22.2 渠道管理能力
需要建设：
- 支付渠道注册。
- 渠道启用和停用。
- 渠道商户配置。
- 商户密钥管理。
- 证书管理。
- 支付方式配置。
- 币种及地区支持。
- 渠道回调配置。
- 渠道健康状态。
- 渠道交易查询。
- 渠道对账文件处理。
密钥应由 KMS 或受控密钥管理机制管理，不能明文存放于业务配置表或代码仓库。
22.3 新渠道接入验收
新增一个支付渠道时，应满足：
1. 只需要新增对应 Adapter 和渠道配置。
2. 不修改订单中心核心业务逻辑。
3. 不改变业务应用的标准支付接口。
4. 支持支付发起、查询、回调、退款。
5. 支持渠道错误码映射。
6. 支持渠道对账。
7. 通过统一支付渠道测试集。
二十三、统一可观测性与交易运营分析
23.1 全链路交易追踪
平台必须支持通过以下任一标识追踪交易：
- biz_order_no。
- order_id。
- order_no。
- payment_id。
- channel_transaction_no。
- refund_id。
- trace_id。
通过订单详情可以关联查看：
业务应用请求
    ↓
商品报价
    ↓
订单创建
    ↓
支付发起
    ↓
支付渠道交互
    ↓
支付结果通知
    ↓
订单状态更新
    ↓
退款及补偿
23.2 运营指标
指标	统计维度
商品数量	Tenant / App / 商品类型
商品发布数量	Tenant / 类目
报价成功率	Tenant / App / SKU
订单创建量	Tenant / App / 业务类型
订单支付率	Tenant / App / 渠道
支付成功率	渠道 / 币种 / 地区
退款率	Tenant / App / 渠道
API 调用量	App / API / 时间
API 错误率	App / API / 错误码
消息积压	服务 / Topic / 消费组
UNKNOWN 交易量	支付渠道 / 时间
异常退款量	渠道 / 业务应用
23.3 统一交易异常中心
需要提供统一异常工作台，集中展示：
- 订单状态与支付状态不一致。
- 支付 UNKNOWN。
- 支付成功但订单未更新。
- 退款 UNKNOWN。
- 消息发布失败。
- 消息消费失败。
- Webhook 通知失败。
- 渠道对账差异。
- 超时未处理交易。
异常工作台必须支持：
1. 异常自动识别。
2. 异常等级分类。
3. 责任服务识别。
4. 自动重试。
5. 人工处理。
6. 补偿结果追踪。
7. 审计记录。
人工处理不能直接修改资金事实，应通过受控业务操作完成修复。
二十四、自动化接入验收体系
要避免每个业务接入都重新组织一次大量人工联调，需要将接入验收标准自动化。
24.1 自动化测试包
建议建设：

trade-platform-integration-test

测试模块：
integration-test/
├── authentication/
├── product/
├── pricing/
├── order/
├── payment/
├── refund/
├── idempotency/
├── webhook/
├── tenant-isolation/
├── concurrency/
├── failure-recovery/
└── end-to-end/
24.2 自动化验收内容
测试类型	自动化测试目标
认证测试	凭证有效、无效、过期
权限测试	Tenant / App 隔离
商品测试	查询、授权、上下架
报价测试	规则匹配、过期、价格版本
订单测试	创建、查询、取消、幂等
支付测试	发起、成功、失败、UNKNOWN
退款测试	全额、部分、并发、超额
回调测试	验签、重复通知、通知失败
事件测试	重复投递、消息积压、恢复
并发测试	取消与支付竞争、并发退款
安全测试	越权、重放、敏感信息泄露
端到端测试	完整交易闭环
24.3 接入验收自动化流程
业务方获得 Sandbox 凭证后，执行自动化测试：
1. 验证认证。
2. 验证商品查询。
3. 验证报价。
4. 验证订单创建。
5. 验证支付发起。
6. 验证支付回调。
7. 验证订单状态。
8. 验证退款。
9. 验证异常场景。
10. 输出接入测试报告。
报告至少包含：
- 测试项。
- 测试结果。
- 请求及响应摘要。
- 失败原因。
- Trace ID。
- 失败时间。
- 修复建议。
自动化测试通过不替代生产安全审批，但可以作为业务接入 UAT 的标准准入条件。
二十五、平台安全、隔离及治理能力
25.1 多租户隔离
必须从以下维度实现隔离：
- 数据隔离。
- API 权限隔离。
- 商品授权隔离。
- 支付渠道隔离。
- 回调地址隔离。
- 日志和审计数据隔离。
- 管理后台数据权限隔离。
商品跨租户共享必须通过明确授权关系完成，不允许依赖空 Tenant ID 表达共享。
25.2 应用安全
建设以下能力：
- Client Secret 定期轮换。
- 支付渠道密钥托管。
- 请求签名。
- 防重放。
- IP 白名单。
- 接口限流。
- 敏感数据脱敏。
- 管理员双因素认证。
- 关键操作二次确认。
- 权限变更审计。
25.3 平台治理
需要建立：
1. API 设计评审机制。
2. 数据模型评审机制。
3. 事件 Schema 评审机制。
4. SDK 版本发布机制。
5. 应用接入审批机制。
6. 生产配置变更审批机制。
7. 支付渠道上线审批机制。
8. 安全和合规检查机制。
9. 故障复盘机制。
10. 服务 SLA 管理机制。
二十六、业务接入实施标准
26.1 标准接入交付包
每次业务接入应提供标准交付包：
交付物	内容
接入申请	Tenant、App、业务类型
接口权限	API Scope
商品授权	商品和 SKU 访问范围
渠道配置	支付渠道及商户配置
SDK	对应版本 SDK
接入文档	API 和调用示例
回调配置	回调地址及验签
测试数据	测试商品、价格和支付账户
自动化报告	接入测试结果
上线申请	UAT 结果及发布审批
26.2 新业务接入标准流程
阶段	工作内容	平台方责任	业务方责任	完成标准
1. 接入申请	创建 Tenant / App	审批及分配	提交申请	应用创建完成
2. 权限配置	API、商品、渠道授权	配置权限	确认业务需求	权限可用
3. 技术接入	SDK、API、回调	提供 SDK 和文档	完成代码接入	接口联通
4. 联调测试	商品到支付	提供 Sandbox	完成业务测试	核心流程通过
5. 联合验收	异常和退款	组织平台验收	配合验证	测试报告通过
6. 生产发布	生产凭证及配置	发布审批	完成上线准备	业务正式上线
7. 运营观察	交易及异常监控	提供运营支持	反馈业务情况	运行稳定
26.3 接入时间目标
建议建立以下目标作为平台运营指标，而不是未经验证的现有承诺：
接入类型	目标周期	说明
标准商品查询	1 个工作日内	使用现有商品及 SDK
标准交易接入	3～5 个工作日	不包含业务前端开发
新支付渠道接入	独立评估	取决于渠道资质、接口和合规要求
复杂业务定制	单独评估	不纳入标准接入周期
最终周期需要通过首个业务接入试点测量后冻结。
二十七、研发任务分解及实施路线图
建议在原三中心研发计划基础上，增加平台产品化专项。
27.1 研发工作流
工作流	主要任务	优先级
W1：核心交易服务	商品、订单、支付核心能力	P0
W2：公共基础能力	IAM、Tenant、App、Gateway、Audit	P0
W3：接口与事件规范	OpenAPI、错误码、事件契约	P0
W4：SDK 与示例	Java SDK、Spring Boot Starter、Demo	P0
W5：业务接入工具	Sandbox、Mock、Webhook 管理	P1
W6：统一管理后台	租户、应用、交易及渠道管理	P1
W7：统一运营监控	交易追踪、异常中心、运营分析	P1
W8：自动化验收	API 测试、E2E、并发及异常测试	P0
W9：安全治理	密钥、权限、租户隔离、安全审计	P0
W10：平台运维	部署、监控、告警、备份、恢复	P0
27.2 建议实施阶段
阶段	建设重点	主要交付物	退出条件
Phase 1	核心交易服务及统一契约	三中心核心 API、状态机、事件规范	核心服务可以联调
Phase 2	公共能力及 SDK	IAM、App、幂等、通知、Java SDK	接入方能够通过 SDK 调用
Phase 3	开发者平台及 Sandbox	应用管理、文档、测试环境、Mock	业务方可以自助联调
Phase 4	统一运营和异常管理	交易工作台、渠道管理、告警	交易异常可以定位及恢复
Phase 5	首个业务试点	接入 Demo、测试报告、生产上线	完成真实业务闭环
Phase 6	多业务复制接入	标准接入包、接入规范、运营指标	新业务可复用既有能力
27.3 关键里程碑
里程碑	目标	交付标准
M1	三中心核心功能完成	单服务验收通过
M2	三中心交易链路打通	商品、订单、支付、退款闭环
M3	SDK 发布	Java SDK 及示例工程可运行
M4	Sandbox 可用	业务方能够自助联调
M5	自动化验收可用	自动生成接入测试报告
M6	首个业务接入完成	真实业务 UAT 通过
M7	平台产品化验收	第二个业务可复用平台接入
二十八、平台产品化验收专项
原有商品、订单、支付三个中心的验收之外，增加平台级验收。
28.1 平台级验收清单
编号	验收项	验收标准	优先级
PL-001	Tenant 管理	能够独立创建和管理租户	P0
PL-002	App 管理	能够独立注册业务应用	P0
PL-003	凭证管理	支持凭证发放及轮换	P0
PL-004	API 权限	支持应用级 API Scope	P0
PL-005	商品授权	支持跨业务应用商品授权	P0
PL-006	渠道授权	支持应用级支付渠道配置	P0
PL-007	API 契约	统一 OpenAPI 规范	P0
PL-008	错误码	统一错误码和处理说明	P0
PL-009	SDK	Java SDK 可安装及调用	P0
PL-010	接入 Demo	独立业务应用示例可运行	P0
PL-011	Sandbox	提供独立测试环境	P1
PL-012	Mock 支付	能模拟支付成功、失败、超时	P0
PL-013	Webhook	支持配置、验签、重试及查询	P0
PL-014	自动化验收	能够执行完整交易测试集	P0
PL-015	API 版本治理	支持兼容和废弃管理	P1
PL-016	交易追踪	能关联商品、订单、支付、退款	P0
PL-017	异常工作台	能识别和追踪交易异常	P1
PL-018	运营分析	能按 Tenant / App 统计业务指标	P1
PL-019	安全审计	关键操作完整留痕	P0
PL-020	运维恢复	支持异常重试、补偿和恢复	P0
28.2 平台化终极验收场景
场景 PL-E2E-001：新增一个完全独立的业务系统，不修改三个中心核心代码，完成完整交易接入。

验收步骤：
1. 创建新的 Tenant。
2. 创建新的 App。
3. 配置认证凭证。
4. 授予商品访问权限。
5. 授予支付渠道权限。
6. 下载现有 Java SDK。
7. 使用 SDK 查询商品。
8. 获取报价。
9. 创建订单。
10. 发起支付。
11. 接收支付通知。
12. 查询订单状态。
13. 发起退款。
14. 查询退款结果。
15. 运行自动化接入测试。
16. 输出接入验收报告。
预期结果：
- 新业务无需修改商品中心、订单中心、支付中心的核心业务代码。
- 新业务无需自行实现支付渠道适配。
- 新业务无需重复开发认证、签名和幂等基础能力。
- 新业务能够使用统一 SDK 和 OpenAPI。
- 新业务能够通过 Sandbox 完成端到端验证。
- 新业务的交易数据与其他业务隔离。
- 平台能够统一监控该业务的交易情况。
这是判断平台是否真正具备复用能力的核心验收场景。
二十九、平台建设完成度及运营指标
平台建设完成后，建议持续跟踪以下指标：
指标	定义	目标方向
新业务接入周期	从申请到 UAT 通过的时间	持续缩短
SDK 覆盖率	使用标准 SDK 的业务接入占比	持续提高
标准 API 复用率	使用标准接口完成交易的业务占比	持续提高
核心代码改动率	新业务接入引起核心服务代码改动的比例	越低越好
自助接入率	无需平台研发逐步手工协助的接入占比	持续提高
自动化验收覆盖率	自动化测试覆盖的接入必测项比例	逐步达到 100%
交易成功率	正常交易最终完成比例	持续提高
异常恢复时间	交易异常从发现到恢复的时间	持续缩短
API 可用性	核心 API 可用性	满足 SLA
平台复用业务数	已接入的独立业务系统数量	持续增长
建议将以下指标作为平台化成熟度的重要判断：

第二个业务系统接入时，不应再重复建设第一个业务系统已经使用过的认证、商品查询、订单、支付、回调和退款能力。
三十、建设范围边界与优先级决策
为了避免平台建设无限扩张，建议明确首期范围。
30.1 首期必须完成
- 商品中心、订单中心、支付中心核心业务能力。
- IAM、Tenant、App 统一身份体系。
- API Gateway 及统一认证。
- 统一 OpenAPI 和错误码。
- 统一幂等、审计、Trace。
- Outbox / Inbox 事件机制。
- Java SDK。
- Spring Boot Starter。
- 独立业务接入 Demo。
- 支付回调和退款回调处理模板。
- Sandbox 和 Mock 支付能力。
- 自动化交易闭环测试。
- 基础交易监控和异常查询。
- 业务接入及运维操作文档。
30.2 第二阶段建设
- 完整 Developer Portal。
- 统一运营管理后台。
- 多支付渠道管理。
- API 用量分析及限流策略管理。
- Webhook 自助配置。
- 自动化接入报告。
- 统一交易异常工作台。
- 多语言 SDK。
- 业务运营分析报表。
30.3 后续扩展
- 统一营销中心。
- 优惠券及促销规则。
- 库存中心。
- 履约中心。
- 售后服务中心。
- 会员及客户中心。
- 订阅及计费中心。
- 结算及分账中心。
- 多币种及跨区域交易能力。
以上后续能力应按独立领域设计，不建议为了追求“大而全”在首期全部实现。
三十一、最终建设原则
整个公共交易平台遵循以下原则：
1. 业务与平台解耦： 业务应用只承载自身业务流程，公共交易能力由平台统一提供。
2. 标准优先： 能通过标准接口解决的问题，不增加业务专属接口。
3. 配置优先： 能通过租户、应用、权限、商品和渠道配置解决的问题，不增加核心代码分支。
4. SDK 优先： 统一技术能力通过 SDK 提供，减少接入方重复实现。
5. 交易事实唯一： 商品、订单、支付分别维护各自领域事实。
6. 资金安全优先： 任何自动重试和补偿都不能破坏资金正确性。
7. 自动化优先： 将重复接入测试沉淀为自动化工具。
8. 运营闭环： 平台不仅要能处理交易，还要能监控、分析、排障和恢复。
9. 渐进式建设： 首期完成标准交易闭环，再逐步建设完整开发者平台和生态服务。
最终目标：建设一套面向多业务系统的公共交易服务平台。商品、订单、支付等基础能力统一建设，业务通过标准化、配置化、自助化方式接入，后续新增业务主要投入自身业务逻辑开发，而不是重复建设交易基础设施。
我建议增加一个关键的项目管理要求
除了上述建设事项，建议在整个项目中增加一个独立的验收指标：

“第二业务接入验证”必须成为平台最终验收门槛。

原因是第一个业务接入成功，只能证明平台能用；第二个业务能够复用已有能力，才证明平台具备真正的产品化能力。

因此，最终交付不能停留在三个中心上线，也不能停留在 Java SDK 发布，而应该形成以下交付闭环：
平台产品化交付闭环
1. 公共交易服务
   
   商品中心、订单中心、支付中心稳定运行。
2. 公共技术能力
   
   IAM、Tenant、App、Gateway、幂等、审计、事件统一。
3. 标准接入工具
   
   OpenAPI、Java SDK、Starter、接入 Demo、Sandbox。
4. 运营与管理
   
   统一管理后台、交易监控、渠道管理、异常工作台。
5. 第一个业务接入
   
   验证平台端到端交易能力。
6. 第二个业务复用接入
   
   验证不修改三个中心核心代码即可完成接入。
最终平台化验收标准
第二个独立业务成功复用平台能力，完成商品、订单、支付、退款完整闭环。
我建议下一步将这些事项进一步拆成一份跨商品中心、订单中心、支付中心及公共平台团队的研发 WBS、责任矩阵和里程碑计划，避免平台化建设事项只停留在方案层面。

详细技术方案请输出
本次技术方案将以**公共交易服务平台（Trade Platform）**为整体建设对象，而不是简单地把商品中心、订单中心、支付中心拼接在一起。

技术设计遵循一个核心原则：

业务差异留在业务接入层，通用交易能力沉淀在平台层，资金与交易事实由领域服务独立维护。

基于此前已经确定的技术方向，方案继续采用 Java 21、Spring Boot 3.x、PostgreSQL 16+、Maven、Docker，保留未来向 Kubernetes 平滑迁移的能力。订单中心、支付中心保持独立微服务和独立数据库；商品中心首期采用模块化单体，成熟后再根据负载和团队边界拆分。

这份方案会覆盖总体架构、服务拆分、数据库模型、API 契约、事件机制、SDK、开发者平台、业务接入流程、安全隔离、部署、测试和研发交付标准。重点不是把所有模块都做成微服务，而是让新增业务能够通过配置和标准接口复用既有能力。
公共交易服务平台详细技术设计方案
项目名称： Trade Platform
文档版本： V1.0
技术基线： Java 21 + Spring Boot 3.x + PostgreSQL 16+
架构模式： 微服务 + 模块化领域设计 + API/Event 双通道协作
部署模式： Docker 容器化，预留 Kubernetes 演进能力
建设目标： 平台建设一次，业务接入多次
第一章：总体技术架构
1.1 建设目标
建设统一的公共交易服务平台，向多个业务应用提供标准化商品、报价、订单、支付及退款能力。

平台需要解决五个核心问题：
1. 多个业务系统如何统一接入。
2. 多个业务系统如何复用商品、订单、支付能力。
3. 如何保证订单和资金数据的一致性。
4. 如何通过配置支持不同业务的差异化需求。
5. 如何让新增业务不需要重复开发交易基础设施。
整体采用分层、分域设计：
- 接入层：面向业务应用和外部合作伙伴。
- 平台基础层：统一认证、租户、应用、权限、幂等和审计。
- 交易服务层：商品、订单、支付等核心领域。
- 事件集成层：服务间异步事件协作。
- 开发者平台：API、SDK、Sandbox、自助接入。
- 运营管理层：租户、应用、商品、交易、支付和异常管理。
- 基础设施层：数据库、缓存、消息、对象存储、日志和监控。
1.2 总体架构图
flowchart TB
    subgraph CLIENT["业务接入层"]
        A1["业务系统 A"]
        A2["业务系统 B"]
        A3["小程序 / APP / Web"]
        A4["外部合作伙伴"]
    end

    subgraph DEV["开发者平台"]
        D1["Developer Portal"]
        D2["API / OpenAPI"]
        D3["Java SDK"]
        D4["Sandbox / Mock"]
        D5["接入测试中心"]
    end

    subgraph ACCESS["统一接入层"]
        G1["API Gateway"]
        G2["IAM / OAuth2"]
        G3["Tenant / App"]
        G4["API Scope / Rate Limit"]
        G5["Signature / Idempotency"]
    end

    subgraph PLATFORM["公共交易服务层"]
        P1["Product Center"]
        P2["Order Center"]
        P3["Payment Center"]
        P4["Notification Center"]
        P5["Audit Service"]
    end

    subgraph EVENT["事件集成层"]
        E1["Transactional Outbox"]
        E2["Message Broker"]
        E3["Inbox / Consumer"]
    end

    subgraph OPS["平台运营管理层"]
        O1["租户应用管理"]
        O2["商品运营管理"]
        O3["订单支付管理"]
        O4["渠道及退款管理"]
        O5["异常交易工作台"]
        O6["运营数据分析"]
    end

    subgraph INFRA["基础设施"]
        I1["PostgreSQL"]
        I2["Redis"]
        I3["Object Storage"]
        I4["Observability"]
        I5["KMS"]
    end

    CLIENT --> G1
    DEV --> G1
    G1 --> G2
    G1 --> G3
    G1 --> PLATFORM
    PLATFORM --> EVENT
    EVENT --> PLATFORM
    PLATFORM --> INFRA
    OPS --> PLATFORM
1.3 核心架构决策
架构事项	技术决策	说明
核心服务	微服务架构	商品、订单、支付分别定义领域边界
商品中心	模块化单体起步	内部按领域模块拆分，预留独立部署
订单中心	独立微服务	订单事实唯一来源
支付中心	独立微服务	支付、退款及对账事实唯一来源
IAM	独立公共服务	统一应用身份和权限
Tenant	独立公共服务	统一租户管理
Developer Portal	独立应用	管理业务接入和开发者体验
API Gateway	独立基础设施	统一流量入口
消息机制	Outbox + MQ + Inbox	可靠事件协作
缓存	Redis	缓存和短期状态辅助，不作为交易事实来源
数据库	PostgreSQL 16+	各领域服务独立管理
文件	S3 兼容对象存储	商品媒体和业务文件
密钥	KMS Provider	统一密钥托管
部署	Docker	后续迁移 K8s
第二章：微服务及领域模块拆分
2.1 服务清单
建议将服务分成三类。
A. 核心交易服务
服务	职责	数据库
Product Center	商品、SKU、类目、属性、定价、发布、授权	product_db
Order Center	订单创建、订单状态、订单快照、订单取消	order_db
Payment Center	支付、退款、渠道交互、支付查询、对账	payment_db
B. 公共平台服务
服务	职责	数据库
IAM Service	应用身份、认证、授权	iam_db
Tenant Service	租户生命周期、租户配置	tenant_db
Developer Portal	开发者、应用申请、API 文档、SDK	developer_db
Notification Service	Webhook、通知、重试	notification_db
Audit Service	操作审计、安全审计	audit_db
File Service	文件上传、下载、访问授权	file_db
Config Service	平台及应用配置	config_db
C. 平台基础设施
组件	技术建议	作用
API Gateway	Spring Cloud Gateway 或成熟网关	统一流量入口
Redis	Redis	缓存、限流、短期协调
MQ	RabbitMQ 或 Kafka	事件投递
PostgreSQL	PostgreSQL 16+	交易数据
Object Storage	S3 兼容存储	文件
KMS	云 KMS 或企业密钥管理系统	密钥保护
Observability	OpenTelemetry + Prometheus + Grafana + 日志平台	监控和追踪
部署原则： 逻辑领域边界不等于首期必须独立部署。IAM、Tenant、App 可以作为公共身份域建设；商品中心内部模块先保持统一部署。避免服务过度拆分带来部署、调用和运维复杂度。
2.2 商品中心内部模块
product-center
├── product-domain
│   ├── product
│   ├── sku
│   ├── category
│   ├── attribute
│   ├── media
│   ├── pricing
│   ├── publication
│   └── authorization
│
├── product-application
│   ├── product-command
│   ├── product-query
│   ├── pricing-application
│   └── publication-application
│
├── product-infrastructure
│   ├── persistence
│   ├── cache
│   ├── storage
│   ├── outbox
│   └── messaging
│
└── product-interface
    ├── rest
    ├── event
    └── admin
商品中心负责商品主数据、SKU 和定价规则，不负责维护库存事实。

库存能力后续通过独立 Inventory Center 建设。
2.3 订单中心内部模块
order-center
├── order-domain
│   ├── order
│   ├── order-item
│   ├── order-snapshot
│   ├── order-state
│   ├── cancellation
│   └── refund-projection
│
├── order-application
│   ├── create-order
│   ├── query-order
│   ├── cancel-order
│   └── payment-result-handler
│
├── order-infrastructure
│   ├── persistence
│   ├── product-client
│   ├── payment-client
│   ├── outbox
│   └── inbox
│
└── order-interface
    ├── rest
    └── event
订单中心是订单状态的唯一权威来源。

订单中心不得直接访问商品中心或支付中心数据库。
2.4 支付中心内部模块
payment-center
├── payment-domain
│   ├── payment
│   ├── refund
│   ├── channel
│   ├── transaction
│   ├── reconciliation
│   └── payment-state
│
├── payment-application
│   ├── create-payment
│   ├── query-payment
│   ├── payment-notification
│   ├── create-refund
│   └── reconciliation
│
├── payment-infrastructure
│   ├── persistence
│   ├── channel-adapter
│   ├── kms-provider
│   ├── outbox
│   └── inbox
│
└── payment-interface
    ├── rest
    ├── webhook
    └── event
支付中心负责所有支付渠道交互。

业务应用不得直接持有支付渠道密钥或绕过支付中心操作渠道。
第三章：统一身份、租户与应用体系
3.1 设计目标
解决不同业务系统接入时的身份认证和数据隔离问题。

统一身份结构：
Platform
  └── Tenant
       └── App
            ├── API Scopes
            ├── Product Grants
            ├── Payment Channel Grants
            ├── Callback Config
            └── Rate Limit Policy
一个 Tenant 可以拥有多个 App。

一个 App 可以拥有多个 API Scope 和商品、支付渠道授权。
3.2 认证方案
建议采用 OAuth 2.0 Client Credentials 模式，面向服务端到服务端调用。

业务应用使用：
- client_id
- client_secret
- scope
- token_endpoint
获取 Access Token。

推荐采用非对称 JWT 签名验证或由 IAM 管理的令牌机制，避免业务应用共享内部数据库凭证。

认证请求：
POST /oauth2/token
Content-Type: application/x-www-form-urlencoded

grant_type=client_credentials
&client_id=app_demo
&client_secret=***
&scope=product.read order.write payment.write
响应：
{
  "access_token": "eyJ...",
  "token_type": "Bearer",
  "expires_in": 3600,
  "scope": "product.read order.write payment.write"
}
生产环境建议：
- Client Secret 只在服务端保存。
- Secret 支持轮换。
- Access Token 短期有效。
- 高风险操作可增加签名或二次认证。
- 生产与 Sandbox 凭证完全隔离。
3.3 API 权限模型
建议采用 RBAC + Scope + Resource Grant 组合模式。
权限维度	示例
API Scope	product.read
API Scope	order.create
API Scope	payment.create
API Scope	refund.create
Product Grant	指定商品或商品集合
Channel Grant	指定支付渠道
Tenant Grant	租户级资源授权
Environment	DEV / SIT / UAT / PROD
每次 API 请求必须校验：
1. Token 是否有效。
2. Tenant 是否启用。
3. App 是否启用。
4. Scope 是否满足。
5. 资源是否属于当前租户或被明确授权。
6. 当前环境是否允许调用。
3.4 核心数据库设计
iam_client
CREATE TABLE iam_client (
    id UUID PRIMARY KEY,
    tenant_id UUID NOT NULL,
    app_id UUID NOT NULL,
    client_id VARCHAR(128) NOT NULL UNIQUE,
    client_secret_ref VARCHAR(256) NOT NULL,
    status VARCHAR(32) NOT NULL,
    token_ttl_seconds INT NOT NULL DEFAULT 3600,
    created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT now()
);
client_secret_ref 保存 KMS 中的密钥引用，不保存明文 Secret。
iam_app_scope
CREATE TABLE iam_app_scope (
    id UUID PRIMARY KEY,
    tenant_id UUID NOT NULL,
    app_id UUID NOT NULL,
    scope VARCHAR(128) NOT NULL,
    granted_by UUID,
    created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    UNIQUE (tenant_id, app_id, scope)
);
tenant
CREATE TABLE tenant (
    id UUID PRIMARY KEY,
    tenant_code VARCHAR(64) NOT NULL UNIQUE,
    tenant_name VARCHAR(128) NOT NULL,
    status VARCHAR(32) NOT NULL,
    created_at TIMESTAMPTZ NOT NULL DEFAULT now()
);
platform_app
CREATE TABLE platform_app (
    id UUID PRIMARY KEY,
    tenant_id UUID NOT NULL REFERENCES tenant(id),
    app_code VARCHAR(64) NOT NULL,
    app_name VARCHAR(128) NOT NULL,
    environment VARCHAR(16) NOT NULL,
    status VARCHAR(32) NOT NULL,
    created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    UNIQUE (tenant_id, app_code, environment)
);
实际实现中还需要增加凭证轮换记录、应用回调配置、限流策略和权限变更审计表。
第四章：商品中心技术设计
4.1 核心数据模型
erDiagram
    PRODUCT_CATEGORY ||--o{ PRODUCT : contains
    PRODUCT ||--o{ PRODUCT_SKU : contains
    PRODUCT ||--o{ PRODUCT_MEDIA : has
    PRODUCT ||--o{ PRODUCT_ATTRIBUTE_VALUE : has
    PRODUCT_SKU ||--o{ SKU_SPEC_VALUE : has
    PRICE_LIST ||--o{ PRODUCT_PRICE : contains
    PRICE_LIST ||--o{ PRICE_RULE : defines
    PRICE_RULE ||--o{ PRICE_RULE_TIER : contains
    PRODUCT ||--o{ PRODUCT_PUBLISH_RECORD : records
    PRODUCT ||--o{ PRODUCT_CHANNEL_GRANT : grants
    PRICE_LIST ||--o{ PRICE_QUOTE : snapshots
4.2 核心表设计
商品中心至少包含：
表	说明
product_category	商品类目
product	商品主表
product_sku	SKU
attribute_definition	属性定义
product_attribute_value	商品属性值
sku_spec_value	SKU 规格
product_media	商品媒体
price_list	价格表
product_price	基础价格
price_rule	定价规则
price_rule_tier	阶梯价格
price_quote	报价记录
product_publish_record	发布记录
product_channel_grant	商品授权
product_audit_log	商品审计
idempotency_record	幂等记录
outbox_event	事件发件箱
商品中心数据库必须确保商品和 SKU 归属关系受到数据库约束保护。

多租户关系应使用 tenant_id、app_id 及组合唯一键、外键约束等方式落实，不能只依赖业务代码判断。
4.3 商品生命周期
DRAFT
  ↓
PENDING_REVIEW
  ↓
APPROVED
  ↓
PUBLISHED
  ↓
OFF_SHELF
  ↓
ARCHIVED
REJECTED 可修改后重新提交。

发布操作需要在事务中完成：
1. 校验商品状态。
2. 校验 SKU。
3. 校验发布必要信息。
4. 校验商品授权配置。
5. 更新商品状态。
6. 生成发布记录。
7. 写入 Outbox Event。
商品状态更新和 Outbox 事件写入必须在同一数据库事务中提交。
4.4 定价引擎
定价引擎建议采用独立领域模块。

输入：
{
  "tenantId": "tenant-001",
  "appId": "app-001",
  "channel": "MINI_PROGRAM",
  "currency": "CNY",
  "skuId": "sku-001",
  "quantity": 10,
  "customerId": "customer-001",
  "businessContext": {}
}
计算过程：
flowchart TD
    A["接收报价请求"]
    B["验证商品和SKU"]
    C["加载价格表版本"]
    D["匹配适用规则"]
    E["按优先级和具体度排序"]
    F{"是否存在匹配规则"}
    G["执行价格计算"]
    H["检查规则冲突"]
    I["保存报价快照"]
    J["返回报价"]
    K["返回明确报价失败"]

    A --> B --> C --> D --> E --> F
    F -->|是| G --> H
    F -->|否| K
    H -->|无冲突| I --> J
    H -->|存在冲突| K
规则：
- 优先级越高，越先匹配。
- 相同优先级时，具体度更高的规则优先。
- 同优先级、同具体度发生冲突时禁止发布。
- 无匹配规则时明确拒绝报价。
- 基础价兜底必须显式配置。
- 已发布规则版本不可直接覆盖。
- 价格计算使用最小货币单位整数。
- 折扣使用 basis points。
- 阶梯价格需要校验数量区间是否重叠。
报价表
CREATE TABLE price_quote (
    id UUID PRIMARY KEY,
    tenant_id UUID NOT NULL,
    app_id UUID NOT NULL,
    quote_no VARCHAR(64) NOT NULL,
    price_list_id UUID NOT NULL,
    price_list_version BIGINT NOT NULL,
    currency CHAR(3) NOT NULL,
    quantity BIGINT NOT NULL,
    unit_price BIGINT NOT NULL,
    total_amount BIGINT NOT NULL,
    matched_rule_id UUID,
    quote_snapshot JSONB NOT NULL,
    status VARCHAR(32) NOT NULL,
    expires_at TIMESTAMPTZ NOT NULL,
    created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    UNIQUE (tenant_id, app_id, quote_no)
);
报价有效期由平台配置及业务规则确定，不应在代码中写死。

订单创建时必须校验报价有效性、适用范围和币种。
第五章：订单中心技术设计
5.1 领域边界
订单中心管理：
- 订单主数据。
- 订单商品快照。
- 订单金额。
- 订单状态。
- 订单取消。
- 支付关联关系。
- 退款状态投影。
订单中心不负责：
- 商品主数据维护。
- 商品定价规则维护。
- 支付渠道直接交互。
- 支付渠道密钥管理。
5.2 核心数据库
order_main
CREATE TABLE order_main (
    id UUID PRIMARY KEY,
    tenant_id UUID NOT NULL,
    app_id UUID NOT NULL,
    order_no VARCHAR(64) NOT NULL,
    biz_type VARCHAR(64) NOT NULL,
    biz_order_no VARCHAR(128) NOT NULL,
    currency CHAR(3) NOT NULL,
    total_amount BIGINT NOT NULL,
    discount_amount BIGINT NOT NULL DEFAULT 0,
    payable_amount BIGINT NOT NULL,
    paid_amount BIGINT NOT NULL DEFAULT 0,
    refunded_amount BIGINT NOT NULL DEFAULT 0,
    status VARCHAR(32) NOT NULL,
    version BIGINT NOT NULL DEFAULT 0,
    created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    UNIQUE (tenant_id, app_id, order_no),
    UNIQUE (tenant_id, app_id, biz_type, biz_order_no),
    CHECK (payable_amount >= 0),
    CHECK (paid_amount >= 0),
    CHECK (refunded_amount >= 0)
);
order_item
CREATE TABLE order_item (
    id UUID PRIMARY KEY,
    order_id UUID NOT NULL REFERENCES order_main(id),
    product_id UUID NOT NULL,
    sku_id UUID NOT NULL,
    product_name VARCHAR(256) NOT NULL,
    sku_snapshot JSONB NOT NULL,
    quantity BIGINT NOT NULL,
    unit_price BIGINT NOT NULL,
    discount_amount BIGINT NOT NULL DEFAULT 0,
    line_amount BIGINT NOT NULL,
    quote_id UUID,
    price_version VARCHAR(128),
    created_at TIMESTAMPTZ NOT NULL DEFAULT now()
);
order_status_history
CREATE TABLE order_status_history (
    id UUID PRIMARY KEY,
    order_id UUID NOT NULL REFERENCES order_main(id),
    from_status VARCHAR(32),
    to_status VARCHAR(32) NOT NULL,
    reason VARCHAR(256),
    operator_type VARCHAR(32) NOT NULL,
    operator_id VARCHAR(128),
    trace_id VARCHAR(128),
    created_at TIMESTAMPTZ NOT NULL DEFAULT now()
);
order_payment_relation
CREATE TABLE order_payment_relation (
    id UUID PRIMARY KEY,
    order_id UUID NOT NULL REFERENCES order_main(id),
    payment_id UUID NOT NULL,
    payment_no VARCHAR(64) NOT NULL,
    amount BIGINT NOT NULL,
    status VARCHAR(32) NOT NULL,
    created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    UNIQUE (payment_id)
);
该表用于关联订单与支付单，不代表订单中心拥有支付事实。
5.3 订单状态机
stateDiagram-v2
    [*] --> CREATED
    CREATED --> PENDING_PAYMENT
    PENDING_PAYMENT --> PAID
    PENDING_PAYMENT --> CANCELLED
    PENDING_PAYMENT --> EXPIRED
    PAID --> REFUNDING
    REFUNDING --> PARTIALLY_REFUNDED
    REFUNDING --> REFUNDED
    PARTIALLY_REFUNDED --> REFUNDING
    PARTIALLY_REFUNDED --> REFUNDED
订单状态变更必须使用条件更新：
UPDATE order_main
SET status = 'PAID',
    paid_amount = :paid_amount,
    version = version + 1,
    updated_at = now()
WHERE id = :order_id
  AND status = 'PENDING_PAYMENT'
  AND version = :expected_version;
更新行数为 0 时，必须重新读取订单状态并按状态机规则处理。
5.4 订单创建事务
订单创建应完成：
1. 校验 Tenant 和 App。
2. 校验业务订单号。
3. 校验幂等键。
4. 校验报价和报价有效期。
5. 校验 SKU 和数量。
6. 计算金额。
7. 保存订单主表。
8. 保存订单商品快照。
9. 保存订单状态历史。
10. 写入 Outbox 事件。
上述写操作在订单中心单个数据库事务中完成。

商品报价验证可以调用商品中心，但不能在两个中心之间假设存在分布式数据库事务。

订单中心必须保存报价和商品快照，后续商品信息变化不能改变历史订单。
第六章：支付中心技术设计
6.1 核心领域
支付中心包括：
- 支付单管理。
- 渠道交易管理。
- 支付结果通知。
- 支付状态查询。
- 退款管理。
- 退款额度控制。
- 渠道对账。
- 资金异常处理。
6.2 支付 Adapter 设计
统一接口：
public interface PaymentChannelAdapter {

    CreatePaymentResult createPayment(
        CreatePaymentCommand command
    );

    ChannelPaymentResult queryPayment(
        QueryPaymentCommand command
    );

    RefundResult refund(
        RefundCommand command
    );

    ChannelRefundResult queryRefund(
        QueryRefundCommand command
    );

    NotificationVerifyResult verifyNotification(
        ChannelNotification notification
    );
}
具体渠道实现：
payment-center
└── channel
    ├── adapter
    │   ├── PaymentChannelAdapter
    │   └── AbstractPaymentChannelAdapter
    ├── alipay
    │   └── AlipayAdapter
    ├── wechat
    │   └── WechatAdapter
    └── adyen
        └── AdyenAdapter
具体渠道是否支持某种支付方式、退款能力、币种或异步通知，必须由渠道能力配置明确声明。

订单中心不感知渠道实现细节。
6.3 支付数据库
payment_main
CREATE TABLE payment_main (
    id UUID PRIMARY KEY,
    tenant_id UUID NOT NULL,
    app_id UUID NOT NULL,
    payment_no VARCHAR(64) NOT NULL,
    order_id UUID NOT NULL,
    order_no VARCHAR(64) NOT NULL,
    channel_code VARCHAR(64) NOT NULL,
    currency CHAR(3) NOT NULL,
    amount BIGINT NOT NULL,
    status VARCHAR(32) NOT NULL,
    channel_transaction_no VARCHAR(128),
    version BIGINT NOT NULL DEFAULT 0,
    created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    UNIQUE (tenant_id, app_id, payment_no),
    CHECK (amount > 0)
);
payment_transaction
CREATE TABLE payment_transaction (
    id UUID PRIMARY KEY,
    payment_id UUID NOT NULL REFERENCES payment_main(id),
    transaction_type VARCHAR(32) NOT NULL,
    request_no VARCHAR(128) NOT NULL,
    channel_transaction_no VARCHAR(128),
    request_snapshot JSONB,
    response_snapshot JSONB,
    status VARCHAR(32) NOT NULL,
    created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    UNIQUE (request_no)
);
refund_main
CREATE TABLE refund_main (
    id UUID PRIMARY KEY,
    tenant_id UUID NOT NULL,
    app_id UUID NOT NULL,
    refund_no VARCHAR(64) NOT NULL,
    payment_id UUID NOT NULL REFERENCES payment_main(id),
    amount BIGINT NOT NULL,
    currency CHAR(3) NOT NULL,
    status VARCHAR(32) NOT NULL,
    channel_refund_no VARCHAR(128),
    created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    UNIQUE (tenant_id, app_id, refund_no),
    CHECK (amount > 0)
);
refund_account
CREATE TABLE refund_account (
    payment_id UUID PRIMARY KEY REFERENCES payment_main(id),
    paid_amount BIGINT NOT NULL,
    refunded_amount BIGINT NOT NULL DEFAULT 0,
    reserved_amount BIGINT NOT NULL DEFAULT 0,
    version BIGINT NOT NULL DEFAULT 0,
    CHECK (paid_amount >= 0),
    CHECK (refunded_amount >= 0),
    CHECK (reserved_amount >= 0),
    CHECK (refunded_amount + reserved_amount <= paid_amount)
);
退款申请必须在事务中锁定退款账户或使用条件更新，保证：
已退款金额 + 退款预占金额 <= 原支付金额
退款处理中及 UNKNOWN 均必须占用可退款额度。
6.4 支付状态机
stateDiagram-v2
    [*] --> INIT
    INIT --> PROCESSING
    PROCESSING --> SUCCESS
    PROCESSING --> FAILED
    PROCESSING --> UNKNOWN
    UNKNOWN --> SUCCESS
    UNKNOWN --> FAILED
    UNKNOWN --> UNKNOWN
UNKNOWN 不能被直接当作 FAILED。

必须通过渠道回调、渠道主动查询或人工核实流程确认真实状态。
6.5 退款状态机
stateDiagram-v2
    [*] --> INIT
    INIT --> PROCESSING
    PROCESSING --> SUCCESS
    PROCESSING --> FAILED
    PROCESSING --> UNKNOWN
    UNKNOWN --> SUCCESS
    UNKNOWN --> FAILED
    UNKNOWN --> UNKNOWN
退款成功后释放预占并累计已退款金额。

退款失败后释放预占。

UNKNOWN 保留预占，直至真实结果得到确认。
第七章：统一 API 设计
7.1 API 路径规范
建议统一使用：
/api/v1/products
/api/v1/skus
/api/v1/pricing/quotes

/api/v1/orders
/api/v1/orders/{orderId}
/api/v1/orders/{orderId}/cancel

/api/v1/payments
/api/v1/payments/{paymentId}

/api/v1/refunds
/api/v1/refunds/{refundId}

/api/v1/apps
/api/v1/tenants
管理后台接口与开放业务 API 应分开授权和管理。
7.2 通用请求头
Authorization: Bearer <access_token>
Content-Type: application/json
Idempotency-Key: <unique-request-key>
X-Trace-Id: <trace-id>
X-Client-Version: <sdk-version>
统一请求响应必须能够追踪：
- tenant_id
- app_id
- request_id
- idempotency_key
- trace_id
这些身份字段应以经过认证的服务端上下文为准，不能允许客户端通过随意填写请求体字段伪造身份。
7.3 统一响应结构
成功响应：
{
  "code": "SUCCESS",
  "message": "Success",
  "requestId": "req-001",
  "traceId": "trace-001",
  "data": {}
}
失败响应：
{
  "code": "QUOTE_EXPIRED",
  "message": "Quote has expired",
  "requestId": "req-001",
  "traceId": "trace-001",
  "details": {}
}
HTTP 状态码和业务错误码需要统一定义。
7.4 商品 API
Method	Endpoint	说明
GET	/api/v1/products	商品列表
GET	/api/v1/products/{id}	商品详情
GET	/api/v1/products/{id}/skus	SKU 列表
POST	/api/v1/pricing/quotes	获取报价
GET	/api/v1/pricing/quotes/{id}	查询报价
管理接口：
Method	Endpoint	说明
POST	/admin/v1/products	创建商品
PUT	/admin/v1/products/{id}	修改商品
POST	/admin/v1/products/{id}/submit	提交审核
POST	/admin/v1/products/{id}/approve	审核通过
POST	/admin/v1/products/{id}/publish	发布商品
POST	/admin/v1/products/{id}/off-shelf	下架商品
7.5 订单 API
Method	Endpoint	说明
POST	/api/v1/orders	创建订单
GET	/api/v1/orders/{id}	订单详情
GET	/api/v1/orders/by-biz-no/{bizOrderNo}	业务订单查询
POST	/api/v1/orders/{id}/cancel	取消订单
GET	/api/v1/orders/{id}/status	查询订单状态
7.6 支付 API
Method	Endpoint	说明
POST	/api/v1/payments	发起支付
GET	/api/v1/payments/{id}	支付详情
GET	/api/v1/payments/by-order/{orderId}	根据订单查询支付
POST	/api/v1/refunds	申请退款
GET	/api/v1/refunds/{id}	退款详情
GET	/api/v1/refunds/by-payment/{paymentId}	查询支付关联退款
支付渠道通知接口独立提供：
/webhooks/v1/payments/{channelCode}
/webhooks/v1/refunds/{channelCode}
7.7 OpenAPI 管理
所有开放接口必须通过 OpenAPI 3.x 管理。

工程中维护：
contracts/
├── common/
│   ├── common-schema.yaml
│   ├── error-code.yaml
│   └── security.yaml
├── product/
│   └── product-api.yaml
├── order/
│   └── order-api.yaml
├── payment/
│   └── payment-api.yaml
└── notification/
    └── notification-api.yaml
OpenAPI 是 SDK 生成、文档发布和接口兼容性检查的唯一契约来源。

禁止接口代码、SDK 和文档长期维护三套不一致的字段定义。
第八章：服务间通信与事件驱动设计
8.1 API 与 Event 的职责
方式	使用场景
同步 API	需要立即获得业务结果
异步 Event	状态变化通知、跨服务最终一致性
定时查询	UNKNOWN 状态核实、对账
Webhook	平台向业务应用通知结果
核心原则：
- 订单创建、支付发起等操作通过 API 进行。
- 支付结果、订单状态变化通过事件传播。
- 最终状态以所属领域服务的事实为准。
- 不依赖消息到达顺序作为唯一状态判断依据。
8.2 Outbox 表
每个需要可靠发布事件的服务维护自己的 Outbox。
CREATE TABLE outbox_event (
    id UUID PRIMARY KEY,
    aggregate_type VARCHAR(64) NOT NULL,
    aggregate_id UUID NOT NULL,
    event_type VARCHAR(128) NOT NULL,
    event_version INT NOT NULL DEFAULT 1,
    payload JSONB NOT NULL,
    status VARCHAR(32) NOT NULL DEFAULT 'PENDING',
    retry_count INT NOT NULL DEFAULT 0,
    available_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    locked_by VARCHAR(128),
    locked_until TIMESTAMPTZ,
    created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    published_at TIMESTAMPTZ
);
8.3 Outbox Publisher
使用 PostgreSQL：

SELECT ... FOR UPDATE SKIP LOCKED

实现多个 Publisher 并发领取任务。

示例：
WITH picked AS (
    SELECT id
    FROM outbox_event
    WHERE status = 'PENDING'
      AND available_at <= now()
    ORDER BY created_at
    FOR UPDATE SKIP LOCKED
    LIMIT 100
)
UPDATE outbox_event o
SET status = 'PROCESSING',
    locked_by = :worker_id,
    locked_until = now() + interval '60 seconds',
    retry_count = retry_count + 1
FROM picked
WHERE o.id = picked.id
RETURNING o.*;
Publisher 流程：
1. 批量领取事件。
2. 发布消息。
3. 根据 Broker 确认结果标记 PUBLISHED。
4. 失败进入重试。
5. 超过最大次数进入异常队列。
6. 定期回收超时锁定任务。
实际生产实现还需要考虑租约超时、发布确认丢失、重复发布、数据库锁持有时间和批次大小。
8.4 Inbox 表
CREATE TABLE inbox_event (
    id UUID PRIMARY KEY,
    consumer_name VARCHAR(128) NOT NULL,
    event_id UUID NOT NULL,
    event_type VARCHAR(128) NOT NULL,
    status VARCHAR(32) NOT NULL,
    received_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    processed_at TIMESTAMPTZ,
    UNIQUE (consumer_name, event_id)
);
消费流程：
1. 接收消息。
2. 插入 Inbox。
3. 判断 event_id 是否已经处理。
4. 处理业务状态。
5. 更新 Inbox。
6. 提交数据库事务。
7. 返回消费确认。
Inbox 记录和本地业务处理应在同一数据库事务中提交。
8.5 统一事件格式
{
  "id": "01900000-0000-7000-8000-000000000001",
  "type": "PaymentSucceeded",
  "source": "payment-center",
  "specversion": "1.0",
  "subject": "payment/01900000-0000-7000-8000-000000000001",
  "time": "2026-12-23T06:00:00Z",
  "datacontenttype": "application/json",
  "tenantId": "tenant-001",
  "appId": "app-001",
  "traceId": "trace-001",
  "aggregateVersion": 3,
  "data": {
    "paymentId": "01900000-0000-7000-8000-000000000001",
    "orderId": "01900000-0000-7000-8000-000000000002",
    "amount": 20000,
    "currency": "CNY",
    "channelTransactionNo": "CHANNEL-001"
  }
}
事件必须具备唯一 ID、版本及业务关联信息。

消费者需要校验事件所属租户、业务标识和聚合版本，不能仅凭事件内容直接覆盖当前状态。
第九章：订单支付协作及异常补偿
9.1 正常支付流程
sequenceDiagram
    participant B as Business App
    participant O as Order Center
    participant P as Payment Center
    participant C as Payment Channel
    participant M as Message Broker

    B->>O: Create Order
    O->>O: Validate Quote and Save Snapshot
    O-->>B: Order Created

    B->>P: Create Payment
    P->>P: Create Payment Record
    P->>C: Channel Payment Request
    C-->>P: Payment Credential
    P-->>B: Payment Credential

    C->>P: Payment Callback
    P->>P: Verify and Record Payment Success
    P->>M: PaymentSucceeded
    M->>O: Consume Event
    O->>O: CAS Order to PAID
    O->>M: Order Status Event
支付中心记录真实支付事实后，通过可靠事件通知订单中心。

支付中心不允许因订单中心暂时不可用而丢弃支付成功事实。
9.2 支付成功与订单取消竞争
这是资金安全的核心场景。

需要使用订单中心状态机和条件更新决胜。

可能出现：

情况 A：取消先成功
- 订单状态变成 CANCELLED。
- 支付中心收到支付成功事实。
- 支付中心保留 SUCCESS。
- 订单中心拒绝将 CANCELLED 改为 PAID。
- 触发退款、撤销或人工补偿流程。
情况 B：支付先成功
- 订单状态变成 PAID。
- 后续取消请求被拒绝。
- 如业务允许，走正常退款流程。
不得删除、覆盖或忽略真实支付成功事实。
9.3 UNKNOWN 处理
支付中心应建立 UNKNOWN 扫描任务：
1. 查询超过指定时间的 UNKNOWN 支付。
2. 按渠道能力调用查询接口。
3. 根据渠道结果更新支付事实。
4. 产生支付结果事件。
5. 检查订单同步状态。
6. 对无法确认的交易转异常工作台。
查询间隔、最大重试次数及人工升级时间需要按渠道能力配置。
9.4 退款流程
退款申请时：
1. 校验支付状态。
2. 锁定退款账户。
3. 计算可退款金额。
4. 预占退款额度。
5. 创建退款单。
6. 调用支付渠道。
7. 接收渠道退款结果。
8. 更新退款账户。
9. 发布退款结果事件。
10. 订单中心同步退款状态。
退款成功、失败和 UNKNOWN 必须分别处理。
第十章：统一 Java SDK 技术设计
10.1 建设目标
提供统一 Java SDK，减少业务应用重复开发认证、签名、HTTP、幂等、异常处理和回调验签逻辑。

建议 Maven Artifact：
com.company.trade:trade-sdk-core
com.company.trade:trade-sdk-product
com.company.trade:trade-sdk-order
com.company.trade:trade-sdk-payment
com.company.trade:trade-sdk-spring-boot-starter
10.2 SDK 工程结构
trade-platform-sdk-java/
├── trade-sdk-core/
├── trade-sdk-product/
├── trade-sdk-order/
├── trade-sdk-payment/
├── trade-sdk-notification/
├── trade-sdk-spring-boot-starter/
├── trade-sdk-examples/
└── docs/
10.3 SDK 核心配置
trade:
  platform:
    base-url: https://api.example.com
    environment: sandbox
    client-id: ${TRADE_CLIENT_ID}
    client-secret: ${TRADE_CLIENT_SECRET}
    connect-timeout: 3s
    read-timeout: 10s
    trace-enabled: true
    signing-enabled: true
Secret 必须从环境变量或受控密钥管理系统读取。
10.4 SDK 使用示例
TradeClient client = TradeClient.builder()
    .baseUrl(baseUrl)
    .clientId(clientId)
    .clientSecret(clientSecret)
    .build();

// 获取报价
QuoteResponse quote = client.pricing()
    .createQuote(quoteRequest);

// 创建订单
OrderResponse order = client.orders()
    .createOrder(orderRequest);

// 发起支付
PaymentResponse payment = client.payments()
    .createPayment(paymentRequest);

// 查询订单
OrderResponse latest = client.orders()
    .getOrder(order.getOrderId());
以上是目标 API 设计示例，具体方法签名应以 SDK 与 OpenAPI 契约生成结果为准。
10.5 SDK 必须实现
- OAuth Token 自动获取及刷新。
- 统一 HTTP Client。
- 请求签名。
- Trace ID 传递。
- 幂等键传递。
- 错误码转换。
- 请求超时处理。
- 安全重试策略。
- Webhook 验签工具。
- 敏感信息脱敏。
不允许 SDK 自动重试支付、退款等不确定结果的写操作，除非使用原幂等键且服务端明确支持安全结果回放。
第十一章：Developer Portal 技术设计
11.1 功能架构
developer-portal
├── developer
├── tenant-application
├── credential-management
├── api-catalog
├── api-documentation
├── sdk-registry
├── webhook-management
├── sandbox-management
├── integration-test
├── access-approval
└── usage-dashboard
11.2 核心数据库
developer_app
CREATE TABLE developer_app (
    id UUID PRIMARY KEY,
    tenant_id UUID NOT NULL,
    app_id UUID NOT NULL,
    app_name VARCHAR(128) NOT NULL,
    description TEXT,
    status VARCHAR(32) NOT NULL,
    created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    UNIQUE (tenant_id, app_id)
);
app_environment_config
CREATE TABLE app_environment_config (
    id UUID PRIMARY KEY,
    tenant_id UUID NOT NULL,
    app_id UUID NOT NULL,
    environment VARCHAR(16) NOT NULL,
    callback_url TEXT,
    status VARCHAR(32) NOT NULL,
    created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    UNIQUE (tenant_id, app_id, environment)
);
api_subscription
CREATE TABLE api_subscription (
    id UUID PRIMARY KEY,
    tenant_id UUID NOT NULL,
    app_id UUID NOT NULL,
    api_name VARCHAR(128) NOT NULL,
    api_version VARCHAR(32) NOT NULL,
    status VARCHAR(32) NOT NULL,
    approved_by UUID,
    created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    UNIQUE (tenant_id, app_id, api_name, api_version)
);
sdk_release
CREATE TABLE sdk_release (
    id UUID PRIMARY KEY,
    language VARCHAR(32) NOT NULL,
    version VARCHAR(32) NOT NULL,
    artifact_url TEXT NOT NULL,
    checksum VARCHAR(128) NOT NULL,
    api_version VARCHAR(32) NOT NULL,
    status VARCHAR(32) NOT NULL,
    created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    UNIQUE (language, version)
);
11.3 开发者接入流程
1. 创建开发者账号。
2. 创建 Tenant / App。
3. 申请 API 权限。
4. 获取 Sandbox 凭证。
5. 下载 SDK。
6. 配置测试回调。
7. 执行接入测试。
8. 查看测试报告。
9. 申请 UAT。
10. 生产权限审批。
11. 获取生产凭证。
12. 正式接入。
首期可以先实现管理后台和自动化流程，不必一开始建设复杂的完整开发者门户。
第十二章：统一通知及 Webhook 设计
12.1 通知架构
flowchart TB
    A["领域事件"]
    B["Notification Service"]
    C["通知任务"]
    D["签名及序列化"]
    E["业务应用 Webhook"]
    F["成功记录"]
    G["失败重试"]
    H["死信 / 异常工作台"]

    A --> B --> C --> D --> E
    E --> F
    E --> G --> H
12.2 Webhook 事件
至少支持：
- order.created
- order.paid
- order.cancelled
- order.refunding
- order.refunded
- payment.succeeded
- payment.failed
- payment.unknown
- refund.succeeded
- refund.failed
- refund.unknown
12.3 通知请求格式
{
  "eventId": "event-001",
  "eventType": "payment.succeeded",
  "eventVersion": 1,
  "tenantId": "tenant-001",
  "appId": "app-001",
  "occurredAt": "2026-12-23T06:00:00Z",
  "traceId": "trace-001",
  "data": {
    "paymentId": "payment-001",
    "orderId": "order-001",
    "amount": 20000,
    "currency": "CNY"
  }
}
请求头：
X-Event-Id: event-001
X-Event-Type: payment.succeeded
X-Webhook-Timestamp: 1798005600
X-Webhook-Signature: <signature>
签名建议采用 HMAC-SHA256 或经安全评审确定的非对称签名方式。

业务应用必须基于 eventId 实现通知幂等。

通知成功只代表业务应用确认收到，不代表业务系统已经完成所有内部业务动作。
第十三章：统一运营管理及异常中心
13.1 管理后台功能
trade-admin
├── dashboard
├── tenant-management
├── app-management
├── product-management
├── pricing-management
├── order-management
├── payment-management
├── refund-management
├── channel-management
├── webhook-management
├── exception-management
├── reconciliation-management
├── audit-management
└── system-configuration
13.2 交易详情聚合
交易详情页面应以订单为入口，关联展示：
订单信息
  ├── 商品快照
  ├── 报价信息
  ├── 支付单
  │    ├── 渠道请求
  │    ├── 渠道回调
  │    └── 支付状态历史
  ├── 退款单
  ├── 业务通知
  └── 交易事件及 Trace
聚合查询通过服务 API 实现，不能跨库查询三个中心的数据库。

页面需要清楚区分：
- 权威事实。
- 其他服务同步过来的状态投影。
- 尚未同步或待核实的信息。
13.3 异常工作台
至少识别：
异常类型	自动识别条件
支付未知	支付进入 UNKNOWN
订单未同步	支付成功但订单未更新
退款未知	退款进入 UNKNOWN
消息积压	超过设定阈值
通知失败	Webhook 重试超限
渠道差异	渠道对账不一致
订单异常	状态长时间停留在中间状态
所有补偿操作必须由领域服务提供受控 API 执行，并且必须审计。
第十四章：多租户数据隔离与安全架构
14.1 数据隔离
推荐首期使用：

共享数据库实例 + 独立服务数据库 + tenant_id 逻辑隔离 + 数据库约束。

例如：
product_db
order_db
payment_db
iam_db
tenant_db
不允许商品中心连接 order_db，也不允许支付中心直接修改 order_db。
14.2 PostgreSQL RLS
RLS 可以作为纵深防御，但不建议在连接池租户上下文未完善前盲目启用。

启用前必须确认：
- 每次事务正确设置 tenant 上下文。
- 连接归还连接池时上下文被清理。
- 后台任务具备明确的系统身份。
- 数据库角色不能绕过 RLS。
- 迁移和运维账号权限受到控制。
建议先落实服务层权限校验、复合外键、唯一约束和数据访问封装，再经过专项验证逐步启用 RLS。
14.3 安全基线
- HTTPS。
- OAuth2。
- API Scope。
- HMAC 或非对称签名。
- 防重放。
- KMS。
- 密钥轮换。
- 管理员最小权限。
- 审计日志。
- 敏感字段脱敏。
- SQL 参数化。
- Webhook 验签。
- 生产和 Sandbox 隔离。
第十五章：部署与基础设施设计
15.1 首期部署方案
考虑当前生产资源有限的情况，建议采用 Docker 部署，数据库继续使用外部 PostgreSQL 服务。
flowchart TB
    N["Nginx / Gateway"]
    IAM["IAM / Tenant"]
    P["Product Center"]
    O["Order Center"]
    Y["Payment Center"]
    D["Developer Portal"]
    R["Redis"]
    MQ["Message Broker"]
    DB1["External Product DB"]
    DB2["External Order DB"]
    DB3["External Payment DB"]

    N --> IAM
    N --> P
    N --> O
    N --> Y
    N --> D

    P --> R
    O --> R
    Y --> R

    P --> DB1
    O --> DB2
    Y --> DB3

    P --> MQ
    O --> MQ
    Y --> MQ
首期不应在双核、8GB 的生产机器上同时部署大量基础设施和完整微服务集群。

建议：
- 核心应用按实际资源部署。
- PostgreSQL 使用外部实例。
- MQ 优先评估托管服务或轻量化方案。
- Redis 根据实际负载部署。
- 日志和监控避免过度占用生产资源。
- 保留 Docker Compose 部署基线。
- 在独立环境预先验证 K8s 迁移。
15.2 Docker Compose 目录
deployment/
├── docker-compose.yml
├── .env.example
├── gateway/
├── iam/
├── product/
├── order/
├── payment/
├── developer/
├── notification/
├── monitoring/
└── scripts/
15.3 环境变量管理
SPRING_PROFILES_ACTIVE: prod
DB_URL: ${DB_URL}
DB_USERNAME: ${DB_USERNAME}
DB_PASSWORD: ${DB_PASSWORD}
REDIS_HOST: ${REDIS_HOST}
MQ_BOOTSTRAP_SERVERS: ${MQ_BOOTSTRAP_SERVERS}
KMS_ENDPOINT: ${KMS_ENDPOINT}
生产环境不得将真实密钥写入 Git 仓库或 Docker 镜像。
15.4 K8s 平滑演进准备
提前完成：
- 无状态应用设计。
- 配置外置。
- 健康检查。
- Readiness / Liveness。
- 优雅停机。
- 容器资源限制。
- 连接池参数外置。
- 数据库迁移独立执行。
- 服务不依赖本地持久化文件。
- 镜像版本管理。
- 灰度发布能力。
K8s 迁移前需要完成真实负载下的资源测算，不能仅凭 Docker Compose 能运行就认为已经具备生产级 K8s 部署条件。
第十六章：CI/CD 与研发工程规范
16.1 Git 仓库组织
建议采用 Monorepo 管理平台级公共契约和 SDK，业务服务按领域独立仓库。
trade-platform/
├── trade-contracts/
├── trade-platform-sdk-java/
├── trade-platform-integration-demo/
├── trade-platform-integration-test/
├── trade-developer-portal/
├── trade-admin/
└── trade-deployment/
独立服务仓库：
product-center/
order-center/
payment-center/
iam-service/
tenant-service/
notification-service/
这样可以：
- 独立发布核心服务。
- 统一管理 API 契约。
- 统一管理 SDK。
- 统一维护部署规范。
- 避免所有服务被迫同步发布。
16.2 Maven 工程标准
核心技术基线：
- Java 21。
- Spring Boot 3.x。
- Maven。
- PostgreSQL JDBC。
- Flyway。
- Testcontainers。
- JUnit 5。
- OpenAPI。
- Micrometer。
- OpenTelemetry。
领域层避免依赖 Web、数据库及 MQ 技术实现。
16.3 Jenkins 流水线
flowchart TD
    A["Git Push / Merge Request"]
    B["Code Style / Static Analysis"]
    C["Unit Test"]
    D["Build"]
    E["API Contract Check"]
    F["Integration Test"]
    G["Security Scan"]
    H["Build Docker Image"]
    I["Push Image Registry"]
    J["Deploy DEV"]
    K["E2E Test"]
    L["Deploy SIT / UAT"]
    M["Approval"]
    N["Production Release"]

    A --> B --> C --> D --> E --> F --> G --> H --> I --> J --> K --> L --> M --> N
每个核心服务必须具备：
- 单元测试。
- 集成测试。
- 数据库迁移测试。
- API 契约测试。
- 安全扫描。
- Docker 构建。
- 健康检查。
- 发布和回滚说明。
16.4 API 兼容性检查
合并请求阶段自动检查：
- 删除字段。
- 修改字段类型。
- 修改必填属性。
- 修改枚举值。
- 修改响应结构。
- 删除 API。
- 修改错误码语义。
未经评审不能发布破坏性 API 变更。
第十七章：自动化测试体系
17.1 测试分层
测试类型	主要验证
Unit Test	领域规则
Repository Test	数据库约束
API Test	接口输入输出
Contract Test	服务间契约
Integration Test	服务间集成
E2E Test	完整交易闭环
Concurrency Test	并发状态竞争
Failure Test	网络和消息异常
Security Test	租户隔离和权限
Performance Test	性能和容量
17.2 核心自动化用例
必须覆盖：
1. 商品创建、SKU 创建和发布。
2. 定价规则优先级及冲突。
3. 报价过期。
4. 订单创建幂等。
5. 订单取消。
6. 支付成功。
7. 支付失败。
8. 支付 UNKNOWN。
9. 重复支付回调。
10. 订单取消与支付成功竞争。
11. 全额退款。
12. 部分退款。
13. 并发超额退款。
14. Outbox 重复发布。
15. Inbox 重复消费。
16. Webhook 重试。
17. 多租户隔离。
18. API 权限校验。
19. 渠道对账差异。
20. 故障恢复。
17.3 第二业务接入自动化验收
测试系统必须支持新建测试 App，并完成：
- 认证。
- 商品查询。
- 报价。
- 订单。
- 支付。
- 回调。
- 退款。
- 权限隔离。
输出自动化验收报告。

这项测试是证明平台具备多业务复用能力的关键。
第十八章：关键非功能设计
18.1 可用性
建议核心交易 API 目标：
- 核心服务可用性目标：≥99.9%。
- 核心读接口 P95：≤500ms。
- 核心写接口 P95：≤800ms。
以上为建议目标，需根据真实业务量、支付渠道时延和部署资源通过压测验证后冻结。

支付渠道响应时间不应简单计入平台内部服务处理能力指标。
18.2 可靠性
必须支持：
- 服务超时。
- 熔断。
- 限流。
- 退避重试。
- 幂等。
- Outbox。
- Inbox。
- UNKNOWN 查询。
- 补偿机制。
- 数据备份。
- 恢复演练。
18.3 可观测性
统一采用：
- Trace：OpenTelemetry。
- Metrics：Micrometer / Prometheus。
- Dashboard：Grafana。
- Logs：结构化日志平台。
每笔交易必须具备可追踪的业务标识。

核心指标：
api_request_total
api_error_total
api_latency_seconds
order_created_total
payment_success_total
payment_unknown_total
refund_success_total
outbox_pending_total
inbox_failure_total
webhook_failure_total
第十九章：研发实施计划
建议按照依赖关系分阶段实施，核心交易服务与平台公共能力可以并行开发，但接口契约必须先冻结。
19.1 实施阶段
阶段	工作内容	主要交付
Phase 1	架构及契约冻结	领域边界、DDL、OpenAPI、事件规范
Phase 2	核心交易服务	商品、订单、支付核心能力
Phase 3	公共平台基础能力	IAM、Tenant、App、Gateway、审计
Phase 4	事件与可靠性	Outbox、Inbox、消息治理
Phase 5	SDK 与接入 Demo	Java SDK、Starter、示例应用
Phase 6	Sandbox 和接入测试	Mock、测试数据、自动化测试
Phase 7	运营管理	交易工作台、渠道管理、异常中心
Phase 8	首个业务接入	完整交易闭环
Phase 9	第二业务复用	无核心服务代码修改完成接入
19.2 关键里程碑
里程碑	验收条件
M1	三中心核心接口可用
M2	商品、订单、支付、退款闭环
M3	可靠消息和异常补偿完成
M4	SDK 和 Demo 可运行
M5	Sandbox 及自动化测试可用
M6	首个业务独立接入完成
M7	第二个业务成功复用
第二十章：技术验收标准
20.1 核心服务验收
模块	验收标准
商品中心	商品、SKU、定价、发布及授权正确
订单中心	创建、快照、取消及状态流转正确
支付中心	支付、回调、UNKNOWN、退款正确
IAM	应用认证及 Scope 校验正确
Tenant	租户数据隔离正确
Gateway	路由、限流及认证正确
Event	Outbox / Inbox 可靠性通过
Notification	Webhook 签名、重试和幂等通过
SDK	能完成标准交易流程
Developer Portal	能管理应用、凭证和接入信息
Sandbox	能独立完成支付模拟
运营后台	能追踪订单、支付及退款
20.2 平台化专项验收
必须执行以下场景：

新业务接入测试：
1. 新建 Tenant。
2. 新建 App。
3. 授权 API Scope。
4. 授权商品。
5. 配置支付渠道。
6. 下载 Java SDK。
7. 运行接入 Demo。
8. 完成报价。
9. 完成订单。
10. 完成支付。
11. 完成退款。
12. 通过自动化验收。
验收条件：
- 不修改三个中心核心代码。
- 不复制三个中心的核心业务逻辑。
- 不重复实现认证、签名和幂等机制。
- 不直接连接三个中心的数据库。
- 不直接操作支付渠道。
- 能完成完整交易闭环。
第二十一章：首期交付范围与后续扩展
21.1 首期 P0 必须交付
类别	必须完成
核心交易	商品、订单、支付、退款
公共基础	IAM、Tenant、App、Gateway
安全	认证、Scope、幂等、审计、密钥
契约	OpenAPI、错误码、事件 Schema
可靠性	Outbox、Inbox、UNKNOWN 处理
SDK	Java SDK、Starter
Demo	独立业务接入示例
Sandbox	Mock 支付、测试商品
自动化	核心 E2E 测试
运维	日志、监控、告警、部署文档
21.2 第二阶段 P1
- Developer Portal 完整自助功能。
- 统一交易运营后台。
- 支付渠道管理。
- Webhook 自助配置。
- 自动化接入报告。
- 交易异常工作台。
- API 用量分析。
- SDK 版本治理。
21.3 后续扩展
后续可以独立建设：
- 库存中心。
- 营销中心。
- 优惠券中心。
- 履约中心。
- 售后中心。
- 会员中心。
- 订阅计费中心。
- 结算分账中心。
这些领域可以复用统一身份、商品、订单和支付能力，但不应在首期混入商品中心、订单中心或支付中心的职责。
第二十二章：技术方案最终决策清单
以下事项建议在正式研发启动前冻结。
编号	决策项	建议方案	状态
T-001	技术语言	Java 21	已确定
T-002	Spring Boot	3.x	已确定
T-003	数据库	PostgreSQL 16+	已确定
T-004	部署	Docker 起步，预留 K8s	已确定
T-005	商品中心	模块化单体	建议冻结
T-006	订单中心	独立微服务	已确定
T-007	支付中心	独立微服务	已确定
T-008	SDK	Java SDK + Starter	建议冻结
T-009	API	OpenAPI 3.x	建议冻结
T-010	身份认证	OAuth2 Client Credentials	建议冻结
T-011	多租户	Tenant + App + Scope + Resource Grant	已确定方向
T-012	事件可靠性	Outbox + Inbox	已确定
T-013	MQ	RabbitMQ / Kafka 按负载选型	待决策
T-014	Redis	缓存及短期协调	建议冻结
T-015	KMS	Provider 抽象	已确定方向
T-016	API Gateway	Spring Cloud Gateway 或成熟网关	待决策
T-017	Developer Portal	独立应用	建议冻结
T-018	Sandbox	独立环境 + Mock 渠道	建议冻结
T-019	RLS	分阶段启用	待验证
T-020	API 版本策略	兼容优先，破坏性升级显式版本化	建议冻结
第二十三章：最终技术交付物
正式研发完成后，必须交付以下资产：
代码资产
1. Product Center。
2. Order Center。
3. Payment Center。
4. IAM / Tenant / App。
5. Notification Service。
6. Developer Portal。
7. Trade SDK Java。
8. Trade Integration Demo。
9. Trade Integration Test。
10. Trade Deployment。
技术文档
1. 总体架构设计。
2. 领域模型设计。
3. 数据库 DDL。
4. OpenAPI 规范。
5. 事件 Schema。
6. 状态机设计。
7. 安全设计。
8. SDK 使用说明。
9. 业务接入手册。
10. Sandbox 操作手册。
11. 部署手册。
12. 运维手册。
13. 故障恢复手册。
14. 数据备份恢复手册。
15. API 版本升级手册。
最终验收
必须通过：
- 三中心核心功能验收。
- 端到端交易验收。
- 支付及退款异常验收。
- 多租户隔离验收。
- 自动化测试验收。
- 安全测试验收。
- 性能测试验收。
- 首个业务接入验收。
- 第二个业务复用验收。
最终技术建设原则
本平台不是三个业务系统的简单集合，而是企业级公共交易能力底座。

其最终架构应实现：

一套身份体系： 所有业务统一认证和授权。

一套商品体系： 所有业务复用商品和定价能力。

一套订单体系： 所有业务复用统一订单生命周期。

一套支付体系： 所有业务复用支付、退款及渠道能力。

一套开发体系： 统一 OpenAPI、SDK、Starter 和接入 Demo。

一套运营体系： 统一管理租户、应用、交易、支付和异常。

一套验收体系： 新业务通过标准测试即可验证接入质量。

最终达到：
新业务接入主要通过 Tenant / App 配置、权限授权、SDK 调用和业务逻辑开发完成。公共交易平台不因每增加一个业务系统，就重新建设一套商品、订单、支付和基础技术能力。

这才是“平台建设一次，业务接入多次”的技术落地标准。
方案落地时，我建议特别把握四个技术重点
这些决定会直接影响后续能否真正复用，而不只是架构图上看起来解耦。
1. 业务扩展不要侵入核心交易服务
建议建立独立的业务扩展层：
业务应用层

不同业务自己的流程、页面、业务规则
业务适配层 / Integration Adapter

业务字段映射、业务单号、业务事件订阅、扩展属性
公共交易服务

商品中心、订单中心、支付中心
业务特有字段优先放在业务系统或适配层，不要为了某一个业务频繁修改订单主表和支付主表。
2. 交易数据不能依赖一个统一数据库
三个中心必须保持各自数据所有权：
- 商品中心拥有商品和价格事实。
- 订单中心拥有订单事实。
- 支付中心拥有支付和退款事实。
跨中心查询通过 API 聚合，跨中心状态同步通过事件实现。这是后续扩展支付渠道、接入多个业务系统时保持稳定的关键。
3. SDK、OpenAPI、Demo 必须同步建设
不要等三个中心全部开发完成才做 SDK。

建议先冻结核心 API 契约，再同步开发 SDK 和接入 Demo。否则容易出现服务端接口已经完成，但业务方还需要自行研究调用细节的情况。
4. 首期不要把 Developer Portal 做得过重
建议按这个顺序落地：
1. 先完成统一认证和应用管理。
2. 先发布 OpenAPI 和 Java SDK。
3. 先做可运行的业务接入 Demo。
4. 再做 Sandbox 和 Mock 支付。
5. 最后建设完整的自助开发者门户。
这样可以先验证交易平台是否真正可复用，再投入完整门户建设。
建议冻结的下一步研发基线
我建议把下一阶段拆为三个可以并行推进的交付包：
交付包	核心工作	主要产出
A：核心交易服务	商品、订单、支付、退款及事件协作	三中心可运行服务
B：平台公共能力	IAM、Tenant、App、Gateway、通知、审计	统一公共底座
C：业务接入工具链	OpenAPI、Java SDK、Demo、Sandbox、E2E	可复制的业务接入能力
有一个尚未冻结的关键技术选择：MQ。 我建议在正式研发前，根据现有基础设施和首期消息规模，在 RabbitMQ 与 Kafka 之间作出明确选择，不要为了未来规模提前引入复杂的消息集群。

另外，以上是目标技术设计，不代表所有功能已经在现有 V2 工程中实现。当前商品中心工程仍需要继续补齐 CRUD、发布工作流、Repository、REST API 和集成测试；订单中心、支付中心及平台公共服务也需要按本方案完成实现和联合验证。

你的建议是什么? 事件驱动用MQ 还是 kafka
我的建议是：当前商品中心、订单中心、支付中心的事件驱动架构，首期采用 RabbitMQ（或云厂商托管 MQ），暂不引入 Kafka。

Kafka 不是不合适，而是现阶段引入它的收益不足以覆盖额外的部署、运维和治理成本。建议先把交易链路跑稳，再根据事件规模和数据分析需求演进。
一、为什么我建议先用 RabbitMQ？
首先要区分一个概念：Kafka 本质上是分布式事件流平台，也可以承担消息队列的职责，但它与传统 MQ 的设计侧重点不同。
对比维度	RabbitMQ	Kafka
核心定位	消息队列、异步任务分发	高吞吐事件流、数据管道
典型场景	订单通知、支付结果、退款事件	海量事件采集、实时计算、数据分析
消息路由	灵活，Exchange、Routing Key	Topic、Partition
消息消费	适合任务分发、竞争消费	消费组、分区并行消费
消息重放	能力相对有限	原生支持按保留策略重放
延迟消息	可通过插件或方案实现	通常需要额外设计
运维复杂度	相对较低	相对较高
资源开销	中低，取决于队列和消息量	通常需要更多资源和运维治理
对于当前的交易平台，核心需求是：
- 订单创建后异步通知业务系统。
- 支付成功、失败后通知订单中心。
- 退款结果通知订单中心。
- 商品发布、下架后通知相关业务。
- Webhook 异步投递、失败重试。
- 服务之间解耦，保证消息可靠性。
这些场景 RabbitMQ 都可以满足。
二、建议的整体事件驱动架构
我建议采用：

Transactional Outbox + RabbitMQ + Inbox + 业务消费者

不要让业务服务直接发送 MQ 消息后就认为业务事务完成。
关键设计
1. Outbox：确保业务数据与事件记录一致

以支付成功为例：

同一个 PostgreSQL 事务内完成：
1. 更新支付单为 SUCCEEDED。
2. 写入支付成功事件到 Outbox。
3. 提交数据库事务。
后台 Publisher 定时扫描 Outbox，将事件投递到 RabbitMQ。

即使 MQ 暂时不可用，事件也不会因为数据库事务已提交而丢失。

2. Inbox：确保消费者幂等

消费者收到消息后：
1. 检查 event_id 是否已经处理。
2. 未处理则写入 Inbox。
3. 执行业务处理。
4. 更新处理结果。
5. 提交事务后 ACK 消息。
重复投递不会重复执行核心业务操作。

3. 消息至少一次，不承诺 Exactly-once

需要通过以下机制保障业务正确性：
- event_id 全局唯一。
- 消费端幂等。
- 业务状态 CAS。
- 数据库唯一约束。
- 失败重试和死信队列。
- 定期对账与异常补偿。
三、三个中心的事件设计
建议先统一事件规范，再设计 Topic 和路由规则。
事件归属	事件名称	主要消费者
商品中心	product.published	业务应用、搜索服务
商品中心	product.updated	商品缓存、业务应用
商品中心	product.off_shelf	业务应用
订单中心	order.created	业务应用、通知服务
订单中心	order.cancelled	商品/库存相关业务
订单中心	order.closed	业务应用
支付中心	payment.succeeded	订单中心、业务应用
支付中心	payment.failed	订单中心
支付中心	refund.succeeded	订单中心、业务应用
支付中心	refund.failed	订单中心
注意：库存中心是独立服务，商品中心不管理库存事实。订单库存预占、释放等事件，应由订单与库存服务之间的接口和事件协作完成。
事件统一格式
建议所有服务使用统一事件信封：
{
  "event_id": "019b...",
  "event_type": "payment.succeeded",
  "event_version": 1,
  "tenant_id": "tenant-001",
  "app_id": "app-001",
  "aggregate_id": "payment-001",
  "aggregate_version": 3,
  "occurred_at": "2026-12-23T08:00:00Z",
  "trace_id": "trace-001",
  "data": {
    "payment_id": "payment-001",
    "order_id": "order-001",
    "amount_minor": 10000,
    "currency": "USD"
  }
}
建议统一约束：
- event_id：全局唯一。
- event_type：事件类型。
- event_version：事件结构版本。
- aggregate_version：业务对象版本，用于检测乱序。
- tenant_id/app_id：租户和应用隔离。
- trace_id：全链路追踪。
- data：事件业务数据。
四、什么时候应该引入 Kafka？
我不建议现在为了架构完整性提前引入 Kafka，但应该保留演进空间。

以下情况出现时，再考虑 Kafka：
触发条件	Kafka 的价值
事件量持续增长，MQ 吞吐成为瓶颈	高吞吐、分区并行
需要保存大量历史事件	长时间事件保留
需要重新消费历史事件	消费偏移量和事件重放
需要实时经营分析	对接 Flink、ClickHouse 等
多个数据平台需要订阅统一事件	事件流分发
需要构建统一数据管道	连接数据仓库、实时计算
届时可以采用：
- RabbitMQ：交易业务异步通知。
- Kafka：数据分析、事件流和实时数据管道。
两者可以共存，不需要把 RabbitMQ 全部替换掉。
五、最终技术选型建议
首期消息中间件
建议采用
RabbitMQ
或者优先选择云厂商托管 MQ，进一步降低运维负担。

首期必须建设的可靠性能力
- Transactional Outbox
- Inbox 幂等消费
- 消息重试与死信队列
- 消息积压监控
- 事件版本管理
- 失败补偿与对账
  
  后续演进
  RabbitMQ
  RabbitMQ + Kafka
  
  当实时分析、事件重放或高吞吐数据管道成为实际需求时，再增加 Kafka。
六、我建议现在冻结的架构决策
决策项	建议
消息中间件	RabbitMQ
消息可靠性	Outbox + Inbox
消息投递语义	At-least-once
消费幂等	event_id + 业务唯一约束
失败处理	有限重试 + DLQ + 人工/自动补偿
消息顺序	按 aggregate_id 设计，结合 aggregate_version 检测
事件规范	统一事件信封和版本管理
部署方式	优先托管 MQ，否则独立 Docker 部署
Kafka	暂不引入，预留事件流扩展能力
还有一个重要建议：不要让 RabbitMQ 成为三个中心之间唯一的业务协作方式。

例如订单中心创建支付单，应通过支付中心的同步 API 获取创建结果；支付成功后再通过事件通知订单中心。也就是说：
- 需要立即得到业务结果的操作，用 API。
- 不要求立即完成的通知、状态传播和异步任务，用 MQ。
- 需要可靠事件发布的操作，用 Outbox。
- 最终业务事实以各自服务数据库为准。
这样既不会把系统设计成全同步的强耦合架构，也不会把所有事情都塞进 MQ，导致业务流程难以追踪。

我的结论：首期 RabbitMQ，架构上预留 Kafka，先把交易一致性和业务接入标准化做好。 这更符合当前三个公共微服务的建设阶段，也更有利于控制长期运维成本。

输出 RabbitMQ 完整实施方案（同时保留Kafka演进）， 以及事件契约、故障恢复等。
思考了 1m 18s

这是最佳实践吗？

好的, 补充更新方案

研发已经交付, 需要结合小程序业务接入, 进行端到端的验证

小程序端到端验证业务范围确认：业务模式=多业务、多商户交易平台；库存管理=部分商品有库存；支付方式=微信支付；验收范围=完整验证：下单、支付、取消、退款。请据此输出可直接执行的端到端测试用例、测试数据、接口联调清单和验收标准。
小程序多业务、多商户交易平台端到端验证方案
测试方案 V1.0
完整交易闭环
研发交付后集成验收
本次验证以多业务、多商户交易平台为目标，覆盖微信支付和部分商品库存管理，验证商品中心、订单中心、支付中心、库存能力、RabbitMQ 事件总线与小程序之间的完整协作。

我建议采用一个统一原则：

以用户真实交易为主线，以跨服务数据一致性为核心，以异常和并发场景作为上线准入门槛。

本方案不假设所有商品都需要库存，也不假设所有商户共用一个微信支付商户号。测试时必须明确业务商户、平台租户、小程序 AppID、微信支付商户号之间的绑定关系，避免只验证单商户单场景，却遗漏平台化接入的关键风险。
一、测试范围与业务规则基线
1.1 本次验证范围
业务模块	验证范围	优先级
小程序	登录、商品浏览、下单、支付、订单查询、取消、退款	P0
商品中心	商品、SKU、价格、上下架、商户归属	P0
订单中心	订单创建、快照、状态流转、取消、退款状态	P0
支付中心	微信支付下单、回调验签、查单、退款、退款回调	P0
库存能力	有库存商品占用、扣减、释放；无库存商品跳过库存流程	P0
事件总线	Outbox、RabbitMQ、Inbox、重试、DLQ、幂等	P0
多业务、多商户	数据隔离、支付配置隔离、订单归属、权限控制	P0
运营监控	交易查询、事件追踪、异常告警、人工恢复	P1
1.2 必须先冻结的业务规则
下面是测试执行时建议采用的规则基线。如果现有 PRD 或已交付系统的规则不同，应以已确认的业务规则为准，并在测试前更新预期结果。
业务规则	建议验收规则
商品库存模式	商品明确标记为有库存或无库存
有库存商品下单	创建订单时完成库存预占
无库存商品下单	不执行库存预占和扣减
未支付订单取消	取消成功，释放已预占库存
支付成功	支付中心确认后，订单进入已支付状态
支付成功后库存	将预占库存转为已售扣减，具体按库存中心模型
已支付订单取消	不能直接按未支付取消处理，走退款或撤销规则
退款	支付中心创建退款单并以渠道结果为准
重复下单请求	同一幂等键只能形成一个有效订单
重复支付请求	同一订单不能产生重复有效支付
重复退款请求	同一退款业务请求不能重复退款
商品价格变化	订单按服务端确认的下单价格生成快照
多商户隔离	商户只能访问授权范围内的商品、订单、支付和退款数据
特别需要明确两个边界：
1. 库存预占、支付成功、库存扣减是三个不同业务动作。必须明确支付成功前后的库存状态，不能把“下单成功”直接等同于“库存已售出”。
2. 平台商户、业务商户和微信支付商户号可能不是一一对应关系。支付中心必须依据服务端商户配置选择正确的支付主体，不能信任小程序传入的商户号。
二、端到端业务流程及状态校验
2.1 有库存商品：完整购买流程
小程序
  │
  ├─ 查询商品 / SKU / 价格
  │
  ▼
订单中心：创建订单
  │
  ├─ 校验商品状态、价格、商户归属
  ├─ 保存商品和价格快照
  ├─ 生成订单
  │
  ▼
库存中心：预占库存
  │
  ├─ 预占成功
  │
  ▼
支付中心：创建支付单
  │
  ▼
微信支付：用户完成付款
  │
  ▼
支付中心：验签并确认支付结果
  │
  ├─ 更新支付单
  ├─ 写入 Outbox
  │
  ▼
RabbitMQ：支付成功事件
  │
  ▼
订单中心：Inbox 幂等消费
  │
  ├─ 更新订单为已支付
  │
  ▼
库存中心：预占转已售
  │
  ▼
小程序：查询并展示支付成功
注意：如果当前系统由订单中心直接调用库存中心，或者由库存中心订阅支付成功事件，测试时按实际架构验证。关键是确保库存预占、确认扣减和释放均有明确的唯一责任方，不能由多个服务重复操作。
2.2 无库存商品：完整购买流程
小程序
  │
  ▼
商品中心：查询无库存商品
  │
  ▼
订单中心：创建订单及商品快照
  │
  ├─ 不调用库存预占
  │
  ▼
支付中心：创建支付单
  │
  ▼
微信支付：用户付款
  │
  ▼
支付中心：确认支付成功
  │
  ▼
RabbitMQ：发布支付成功事件
  │
  ▼
订单中心：更新已支付
  │
  ▼
小程序：展示支付成功
需要验证无库存商品不会因为库存中心没有对应 SKU 库存记录而被错误拒绝，也不能因为跳过库存处理而绕过商品状态、价格和商户权限校验。
2.3 订单与支付状态矩阵
建议至少覆盖以下状态：
订单状态	支付状态	允许操作	预期结果
待支付	未支付	支付	创建有效支付单
待支付	未支付	取消	取消订单，释放预占库存
已支付	支付成功	申请退款	创建退款申请
已支付	支付成功	再次支付	拒绝重复支付
已取消	未支付	支付	拒绝支付
已取消	支付成功	退款/补偿	启动退款或撤销流程
退款中	退款处理中	再次退款	按幂等规则拒绝重复请求
部分退款	部分退款成功	再次退款	仅允许剩余可退金额
已退款	全额退款成功	再次退款	拒绝超额退款
待支付	支付 UNKNOWN	查询支付	主动查单，不直接判失败
具体订单状态名称以已交付系统为准，但必须保证状态转换规则一致。
三、测试环境及测试数据准备
3.1 环境准备清单
环境/组件	准备要求	检查结果
小程序	测试 AppID、体验版、测试用户	待确认
API Gateway	测试域名、鉴权配置	待确认
商品中心	测试商户商品、SKU、价格	待确认
订单中心	独立测试数据库	待确认
支付中心	微信支付沙箱替代方案或正式测试商户	待确认
库存能力	有库存及无库存两种商品数据	待确认
RabbitMQ	独立测试集群及测试 Queue	待确认
PostgreSQL	各服务独立数据库	待确认
微信支付回调	HTTPS 回调地址、验签证书和密钥	待确认
监控与日志	Trace、event_id、order_id 可关联查询	待确认
微信支付特别说明：微信支付的真实下单、通知、查单、退款流程应使用可用的测试商户配置验证。若当前没有官方沙箱能力或对应产品不提供沙箱，应使用小额真实交易的受控测试方案，或将 Mock 测试与真实渠道联调明确分开。Mock 通过不能作为真实支付渠道验收通过的依据。
3.2 测试基础数据
以下数据是建议的测试数据模型，可按实际系统字段调整。所有测试订单金额以服务端商品价格为准。
数据编号	数据对象	测试内容	预期
TEN-001	租户 A	正常交易	正常访问
TEN-002	租户 B	隔离验证	不能访问租户 A 数据
APP-001	业务应用 A	绑定商户 A	使用商户 A 配置
APP-002	业务应用 B	绑定商户 B	使用商户 B 配置
MCH-001	商户 A	微信支付配置 A	正确路由支付
MCH-002	商户 B	微信支付配置 B	正确路由支付
USER-001	用户 A	正常下单	订单归属正确
USER-002	用户 B	正常下单	订单归属正确
SKU-001	有库存商品	库存 10	正常购买
SKU-002	有库存商品	库存 1	并发抢购
SKU-003	有库存商品	库存 0	禁止下单
SKU-004	无库存商品	不维护库存数量	可以购买
SKU-005	已下架商品	不可销售	禁止下单
SKU-006	调价商品	购买期间调整价格	价格快照正确
SKU-007	多规格商品	多个 SKU	SKU 价格和库存正确
建议准备以下订单金额：
订单数据	商品	数量	单价	订单金额
ORD-001	SKU-001	1	¥100.00	¥100.00
ORD-002	SKU-002	1	¥50.00	¥50.00
ORD-003	SKU-004	2	¥30.00	¥60.00
ORD-004	SKU-001	2	¥100.00	¥200.00
ORD-005	SKU-003	1	¥20.00	应拒绝下单
ORD-006	SKU-005	1	¥20.00	应拒绝下单
3.3 微信支付配置数据
至少准备两个商户支付配置，不能只验证同一个微信支付商户号。
配置项	商户 A	商户 B
业务商户 ID	MCH-001	MCH-002
小程序 AppID	APPID-A	APPID-B
微信支付商户号	WX-MCH-A	WX-MCH-B
API V3 密钥	独立配置	独立配置
商户私钥	独立配置	独立配置
平台证书/公钥配置	独立配置	独立配置
支付回调地址	已登记地址	已登记地址
测试重点：
- AppID 与支付商户号的授权绑定正确。
- 支付中心根据订单所属业务商户选择正确的支付配置。
- 不能通过修改前端参数切换到其他商户支付配置。
- 回调验签使用正确商户对应的证书和密钥。
- 商户 A 不能查询商户 B 的支付单和退款单。
这里需要产品和支付研发确认：如果两个业务商户实际共用同一微信支付商户号，测试数据应体现真实的授权关系，而不是为了测试而假造两套微信支付主体。
3.4 测试数据初始化和清理规则
建议准备标准化的测试数据脚本：
e2e-test/
├── data/
│   ├── tenant-data.sql
│   ├── merchant-data.sql
│   ├── user-data.sql
│   ├── product-data.sql
│   ├── sku-data.sql
│   └── inventory-data.sql
├── scripts/
│   ├── init-test-data.sh
│   ├── reset-test-data.sh
│   └── verify-test-data.sh
└── reports/
执行要求：
1. 每轮测试使用独立的 test_run_id。
2. 每个用例生成唯一的幂等键。
3. 订单、支付、退款和事件均记录测试关联标识。
4. 测试数据清理前先确认无真实支付或退款处理中记录。
5. 真实支付测试不能直接通过删除数据库记录清理，应按正常退款、对账和审计流程处理。
四、可直接执行的端到端测试用例
以下用例以“测试步骤、输入、预期结果、核验位置”为执行标准。建议测试人员逐条记录实际订单号、支付单号和事件 ID。
4.1 商品浏览与下单测试
编号	场景	操作步骤	预期结果	优先级
P-001	正常商品查询	用户 A 进入应用 A，查询商品列表	只返回授权范围商品	P0
P-002	商品详情	打开 SKU-001	商品、规格、价格正确	P0
P-003	有库存商品下单	购买 SKU-001 数量 1	创建订单，预占库存 1	P0
P-004	无库存商品下单	购买 SKU-004 数量 2	正常创建订单，不执行库存预占	P0
P-005	库存不足	购买 SKU-003	拒绝下单，不产生有效订单	P0
P-006	商品下架	购买 SKU-005	拒绝下单	P0
P-007	篡改商品价格	修改请求中的单价	服务端重新校验价格，不按前端价格下单	P0
P-008	SKU 与商品不匹配	使用其他商品的 SKU ID	拒绝请求	P0
P-009	重复提交	相同幂等键连续提交两次	只生成一个有效订单	P0
P-010	多商户商品隔离	商户 A 请求商户 B 商品	无权限或不可见	P0
P-011	用户订单隔离	用户 B 查询用户 A 的订单	拒绝访问	P0
P-012	历史订单快照	下单后修改商品名称和价格	历史订单展示原快照	P0
4.2 微信支付测试
编号	场景	操作步骤	预期结果	优先级
PAY-001	正常支付	创建订单，调用微信支付并付款	支付中心记录成功	P0
PAY-002	支付参数	检查小程序支付参数	AppID、时间戳、随机串、签名等正确	P0
PAY-003	商户路由 A	使用商户 A 下单支付	使用商户 A 的微信支付配置	P0
PAY-004	商户路由 B	使用商户 B 下单支付	使用商户 B 的微信支付配置	P0
PAY-005	重复支付请求	同一订单重复创建支付	不产生重复有效支付单	P0
PAY-006	未支付取消后支付	取消订单后再发起支付	订单中心拒绝，支付中心不得产生有效支付	P0
PAY-007	用户取消付款	用户在微信支付界面取消	不能误判为支付成功	P0
PAY-008	微信支付通知	模拟合法渠道通知	验签成功，支付状态更新	P0
PAY-009	重复通知	同一通知重复推送	只处理一次支付结果	P0
PAY-010	非法签名通知	修改通知签名	拒绝处理并记录安全日志	P0
PAY-011	金额不匹配	通知金额与支付单不一致	拒绝确认成功，触发异常告警	P0
PAY-012	通知延迟	支付成功但通知延迟	主动查单最终确认成功	P0
PAY-013	通知丢失	不发送通知	主动查单可恢复支付状态	P0
PAY-014	支付 UNKNOWN	模拟渠道超时	进入 UNKNOWN，不误判失败	P0
PAY-015	跨商户通知	用商户 B 配置处理商户 A 通知	验签或商户匹配失败	P0
微信支付通知验收不能只看 HTTP 返回码，还要核对微信支付通知中的商户信息、订单号、金额、币种、交易状态及签名。通知处理成功后才按微信支付要求返回确认响应。
4.3 订单取消测试
编号	场景	操作步骤	预期结果	优先级
CAN-001	未支付订单取消	创建有库存订单后取消	订单取消，库存释放	P0
CAN-002	无库存订单取消	创建无库存订单后取消	订单取消，不调用库存释放	P0
CAN-003	重复取消	对同一订单连续取消	幂等返回，不重复释放库存	P0
CAN-004	已支付订单取消	对已支付订单发起取消	按退款或售后规则处理	P0
CAN-005	取消与支付并发	同时发起支付成功与取消	最终状态由订单状态机裁决	P0
CAN-006	库存释放失败	模拟库存中心不可用	取消事件可靠重试，库存最终恢复	P0
CAN-007	取消事件重复消费	重复投递取消事件	库存不重复释放	P0
CAN-008	越权取消	用户 B 取消用户 A 的订单	拒绝操作	P0
4.4 退款测试
编号	场景	操作步骤	预期结果	优先级
REF-001	全额退款	已支付订单申请全额退款	退款成功，订单最终退款状态正确	P0
REF-002	部分退款	申请部分退款	退款金额和订单剩余可退金额正确	P0
REF-003	超额退款	申请超过可退金额	拒绝请求	P0
REF-004	重复退款	相同幂等键提交两次	只产生一个有效退款请求	P0
REF-005	渠道退款失败	模拟微信退款失败	记录失败原因，可按规则重试或处理	P0
REF-006	退款超时	模拟退款结果未知	进入 UNKNOWN 并主动查单	P0
REF-007	重复退款通知	重复推送退款成功通知	只确认一次退款结果	P0
REF-008	退款通知金额不匹配	修改通知金额	拒绝确认并告警	P0
REF-009	退款后再次申请	已全额退款后再次退款	拒绝超额退款	P0
REF-010	多商户退款	商户 A、B 分别退款	走对应商户支付配置	P0
REF-011	退款事件延迟	退款成功事件未及时消费	支付中心事实正确，订单最终收敛	P0
REF-012	退款权限隔离	用户 B 申请用户 A 的退款	拒绝操作	P0
部分退款需要特别核对：支付中心的累计退款金额、渠道退款金额、订单中心的已退金额和剩余可退金额必须一致。若系统暂不支持部分退款，应将 REF-002 明确标记为不适用，而不能默认为通过。
4.5 库存专项测试
编号	场景	初始库存	操作	预期结果
INV-001	正常占用	10	下单 1 件	可用库存 9，占用 1
INV-002	支付成功	10	下单 1 件并支付	占用转已售，不能重复扣减
INV-003	取消释放	10	下单 1 件后取消	占用释放，可用库存恢复
INV-004	库存不足	0	下单 1 件	拒绝下单
INV-005	最后一件并发	1	两用户同时购买	最多一个成功预占
INV-006	重复释放	10	重复消费取消事件	库存只释放一次
INV-007	无库存商品	不适用	下单、支付	不执行库存操作
INV-008	库存服务超时	10	创建订单时模拟超时	不产生未经库存确认的有效订单
INV-009	支付成功后库存确认失败	10	模拟库存服务异常	进入可恢复异常状态，最终核对一致
INV-010	多商户库存隔离	各自独立	跨商户查询或扣减	不能操作其他商户库存
特别注意 INV-009： 如果支付成功已经发生，不能因为库存服务失败而回滚支付事实。必须有库存确认重试、人工处理或业务补偿机制。是否退款取决于业务履约规则，不能简单把库存扣减失败直接当作支付失败。
4.6 事件总线与故障恢复测试
编号	故障场景	执行方式	预期结果
EVT-001	Outbox 发布	正常支付成功	事件可靠发布
EVT-002	MQ 停机	支付成功后停止 MQ	支付事实正常保存，事件留在 Outbox
EVT-003	MQ 恢复	恢复 MQ	Outbox 事件最终发布
EVT-004	Publisher 重启	发布过程中终止进程	未确认事件能够重新发布
EVT-005	重复事件	重复发送 event_id	Inbox 幂等
EVT-006	Consumer 重启	消费中终止进程	消息重新投递且无重复业务结果
EVT-007	消费数据库异常	停止消费者 DB	不提前 ACK
EVT-008	临时错误	消费者抛出临时异常	进入延迟重试
EVT-009	永久错误	构造非法事件	进入 DLQ
EVT-010	DLQ 重放	修复后人工重放	恢复成功且有审计
EVT-011	事件乱序	V2 先于 V1	检测版本跳跃，不错误覆盖
EVT-012	跨租户事件	修改 tenant_id	消费端校验权限和数据归属
建议将以上用例执行结果与订单、支付、库存数据核对结合，不要只以 RabbitMQ 管理页面显示消息已投递作为验收依据。
五、接口联调清单
这里区分两类接口：
- 小程序对外业务 API：用户操作入口。
- 微服务内部 API / 事件契约：服务之间的业务协作。
以下接口名称和路径是建议的联调清单，不代表已经交付的 OpenAPI 路径。执行时应与实际 Swagger / OpenAPI 文档逐项映射，不能为了测试而另造一套生产接口。
5.1 小程序对外 API
模块	建议接口	方法	核心检查点
商品	/api/products	GET	商户、租户过滤，分页
商品	/api/products/{productId}	GET	商品状态、详情
SKU	/api/products/{productId}/skus	GET	SKU 规格、价格
价格	/api/prices/quote	POST	服务端计算价格
订单	/api/orders	POST	创建订单、幂等
订单	/api/orders/{orderId}	GET	用户权限、订单快照
订单	/api/orders	GET	用户订单列表
订单	/api/orders/{orderId}/cancel	POST	取消状态机
支付	/api/payments	POST	创建支付单
支付	/api/payments/{paymentId}	GET	支付状态查询
支付	/api/payments/{paymentId}/query	POST	主动查单，若提供此接口
退款	/api/refunds	POST	退款申请
退款	/api/refunds/{refundId}	GET	退款状态查询
5.2 微服务内部 API
调用方	被调用方	接口职责	验证内容
订单中心	商品中心	商品、SKU、价格校验	商户归属、价格版本
订单中心	库存中心	预占库存	幂等、数量、超时
订单中心	库存中心	释放库存	重复释放保护
订单中心	支付中心	支付状态查询	支付事实准确
支付中心	微信支付	统一下单	商户配置、金额、AppID
支付中心	微信支付	主动查单	UNKNOWN 收敛
支付中心	微信支付	申请退款	原交易关联、金额校验
支付中心	微信支付	查询退款	退款状态确认
订单中心	商品中心	历史商品信息（如需要）	不得覆盖订单快照
原则：订单中心可以在创建订单时获取商品信息，但订单创建完成后，订单详情展示应优先使用自身保存的商品快照。
5.3 微信支付渠道接口
重点核对以下渠道能力：
能力	核对项目
JSAPI 下单	AppID、商户号、用户 OpenID、金额、订单号
支付参数	时间戳、随机串、package、签名类型、签名
支付通知	验签、解密、商户号、订单号、金额、交易状态
主动查单	商户订单号、微信支付交易号、交易状态
退款申请	原支付交易、退款单号、退款金额
退款通知/查询	退款单号、退款金额、退款状态
证书及密钥	平台证书、公钥、商户私钥、API V3 密钥的安全配置
注意检查微信支付通知处理的幂等性和响应机制：业务处理成功后才返回成功确认；如果处理失败，应根据微信支付通知协议返回适当响应，使渠道能够按规则重试。不能为了避免重复通知而对所有异常一律返回成功。
5.4 事件契约联调清单
事件	生产者	消费者	核心验证
product.product.published	商品中心	商品相关消费者	商品发布数据
product.product.off_shelf	商品中心	商品相关消费者	下架传播
order.order.created	订单中心	库存等消费者	订单创建后续处理
order.order.cancelled	订单中心	库存、支付中心	库存释放、支付状态核实
payment.payment.succeeded	支付中心	订单中心	订单状态更新
payment.payment.failed	支付中心	订单中心	失败状态传播
payment.refund.succeeded	支付中心	订单中心	退款状态更新
payment.refund.failed	支付中心	订单中心	退款失败处理
对于每个事件，逐项核对：
- event_id 是否唯一。
- event_type 和 event_version 是否正确。
- tenant_id、app_id、biz_type 是否正确。
- aggregate_id 和 aggregate_version 是否正确。
- trace_id、correlation_id 是否贯穿。
- Outbox 是否成功写入。
- Publisher Confirm 是否成功。
- RabbitMQ routing key 是否正确。
- 消费者 Inbox 是否有记录。
- 消费者业务事务是否提交。
- 重复消费是否被拦截。
5.5 接口统一检查项
每个 API 都应检查以下通用要求：
检查项	验收要求
身份认证	未授权请求被拒绝
租户识别	服务端上下文可信，不接受任意前端 tenant_id
商户权限	用户和应用只能访问授权商户
参数校验	金额、数量、商品、SKU 合法
幂等	关键写接口支持幂等控制
超时	调用超时后能查询最终业务状态
错误码	业务错误和系统错误可区分
日志	记录 request_id、trace_id、业务 ID
数据安全	不暴露密钥、完整敏感支付信息
API 版本	向后兼容，不随意改变字段语义
六、跨服务数据一致性核对
这是本次验收最重要的部分之一。

不能仅凭小程序页面显示支付成功，就判定交易闭环通过。需要在数据库、渠道和事件链路之间做交叉核验。
6.1 一笔正常订单的数据核对
以 ORD-001 为例，用户购买有库存商品一件，支付 ¥100.00。
核对对象	应有数据	验证要求
商品中心	product_id、sku_id、商户归属、价格	下单时商品有效
订单中心	order_id、金额、商品快照	金额 ¥100.00，状态已支付
库存中心	SKU-001 库存记录	占用转已售，不重复扣减
支付中心	payment_id、订单号、支付金额	支付成功
微信支付	微信支付交易号	实际支付 ¥100.00
Outbox	payment.succeeded	事件发布记录存在
RabbitMQ	对应消息	发布、路由和消费记录完整
Inbox	event_id	订单中心消费成功
小程序	订单详情	显示支付成功
6.2 退款后的数据核对
以 ORD-001 全额退款为例：
核对对象	预期数据
订单中心	订单退款状态与退款金额正确
支付中心	原支付单仍保留支付成功事实
支付中心	新建退款单，关联原支付单
微信支付	退款成功记录及退款单号
Outbox	refund.succeeded 事件
Inbox	订单中心成功消费退款事件
小程序	展示退款成功和金额
账务数据	支付金额 ¥100.00，退款金额 ¥100.00，净支付金额 ¥0.00
不能将退款成功直接处理成删除原支付单或把支付状态改为支付失败。 原支付事实和退款事实必须分别保存。
6.3 建议增加一份交易对账 SQL / 查询报表
至少支持以下字段：
test_run_id
tenant_id
app_id
merchant_id
user_id
product_id
sku_id
order_id
payment_id
refund_id
wechat_transaction_id
wechat_refund_id
event_id
order_status
payment_status
refund_status
inventory_status
order_amount
paid_amount
refunded_amount
net_paid_amount
created_at
updated_at
对账规则：
订单金额 = 支付金额（全额支付场景）

支付金额 >= 累计退款金额

净支付金额 = 支付金额 - 累计退款金额

库存预占数量 = 已确认占用 + 已释放 + 已转已售
（按库存中心实际模型核算，避免重复统计）
对于部分支付、分次退款、多商品订单等情况，需按支付单和退款单逐笔核算，不能简单按订单总额进行一对一比较。
七、关键异常场景的实际执行脚本
建议以下场景由研发和测试共同执行，不只依赖自动化测试工具。
7.1 支付成功后，订单事件消费失败
目的： 验证支付事实不会依赖订单中心消费成功才成立。

执行：
1. 创建 ORD-TEST-001。
2. 使用微信支付完成真实渠道测试支付。
3. 确认支付中心支付单状态为 SUCCEEDED。
4. 暂停订单中心 Consumer。
5. 检查支付中心 Outbox。
6. 检查 RabbitMQ 消息是否存在。
7. 恢复订单中心 Consumer。
8. 检查订单状态是否最终更新为已支付。
9. 检查 Inbox 是否只有一条有效处理记录。
10. 核对支付金额、订单金额和渠道交易号。
预期：
- 支付中心已经确认支付成功。
- 消费者恢复后订单状态最终收敛。
- 不重复扣款。
- 不丢失支付事件。
7.2 取消与支付成功并发
目的： 验证交易状态机和补偿逻辑。

执行：
1. 创建有库存订单。
2. 同时发起订单取消和微信支付成功通知处理。
3. 记录两个请求的时间、请求 ID 和数据库事务结果。
4. 查询订单状态、支付状态和库存状态。
5. 检查是否需要退款或撤销。
6. 检查相关事件是否重复发布。
预期：
- 订单状态符合既定状态机。
- 支付中心保留真实渠道支付事实。
- 不允许订单、支付和库存形成无法解释的矛盾状态。
- 如果渠道已经支付但订单最终取消，必须进入退款或撤销补偿流程。
- 最终结果能够通过查单和对账收敛。
7.3 两个用户抢最后一件库存
目的： 验证库存并发控制。

执行：
1. 将 SKU-002 库存设为 1。
2. 用户 A、用户 B 同时提交下单请求。
3. 使用压测工具同步发起请求。
4. 查询订单和库存记录。
预期：
- 最多一个请求成功预占。
- 不出现可售库存负数。
- 失败用户获得明确库存不足结果。
- 失败请求不产生有效支付单。
7.4 重复退款通知
目的： 验证支付退款幂等。

执行：
1. 创建订单并支付成功。
2. 发起全额退款。
3. 等待微信支付退款成功。
4. 对同一退款通知重复推送。
5. 查询退款单、订单状态、退款累计金额。
预期：
- 退款事实只确认一次。
- 订单退款金额不会重复累加。
- 不产生第二笔渠道退款。
- 重复通知有日志可查。
7.5 多商户支付隔离
目的： 验证公共交易服务支持多商户接入。

执行：
1. 应用 A 创建商户 A 的订单。
2. 应用 B 创建商户 B 的订单。
3. 分别发起微信支付。
4. 核对支付中心选择的商户配置。
5. 使用商户 B 的配置尝试处理商户 A 的回调。
6. 用商户 A 的用户身份查询商户 B 的订单。
预期：
- 支付请求选择正确商户配置。
- 回调按正确商户验签和匹配订单。
- 跨商户请求被拒绝。
- 不发生跨商户数据泄漏。
八、自动化测试实施建议
建议将测试分为接口自动化、业务流程自动化、事件验证和故障注入四个层次。
测试层级	工具建议	主要目标
API 自动化	Postman / Newman 或 REST Assured	接口及业务规则
小程序自动化	微信开发者工具自动化 / miniprogram-automator	用户操作及页面状态
性能测试	JMeter / k6	下单、支付接口压力
数据核对	SQL + Python	订单、支付、库存一致性
消息验证	RabbitMQ 管理接口及日志	Outbox、Inbox、DLQ
故障注入	Toxiproxy、容器停止/重启	超时、网络故障、服务崩溃
8.1 自动化目录建议
e2e-trading-test/
├── config/
│   ├── test-env.yaml
│   ├── merchant-config.yaml
│   └── payment-config.yaml
│
├── test-data/
│   ├── tenant.json
│   ├── merchant.json
│   ├── product.json
│   └── sku.json
│
├── api-tests/
│   ├── product/
│   ├── order/
│   ├── payment/
│   ├── refund/
│   └── inventory/
│
├── mini-program-tests/
│   ├── login.spec.js
│   ├── order.spec.js
│   ├── payment.spec.js
│   └── refund.spec.js
│
├── event-tests/
│   ├── outbox-test
│   ├── inbox-test
│   ├── retry-test
│   ├── dlq-test
│   └── idempotency-test
│
├── consistency/
│   ├── order-payment-check.sql
│   ├── payment-refund-check.sql
│   └── inventory-check.sql
│
├── chaos-tests/
│   ├── mq-outage
│   ├── consumer-crash
│   ├── db-outage
│   └── payment-timeout
│
└── reports/
8.2 建议自动化的关键业务链路
首期优先自动化这六条：
1. 有库存商品下单、支付成功。
2. 无库存商品下单、支付成功。
3. 未支付订单取消、库存释放。
4. 已支付订单全额退款。
5. 支付成功但消息消费失败后恢复。
6. 多商户并行下单、支付和订单隔离。
剩余异常用例可以先由测试人员执行，后续再逐步自动化。
九、验收标准及上线准入
建议将验收标准分成四个等级，避免出现“接口都通了，但交易实际上不可靠”的情况。
9.1 验收指标
验收维度	通过标准	是否阻断上线
商品与下单	P0 场景全部通过	是
微信支付	正常支付、通知、查单全部通过	是
订单取消	未支付取消、重复取消、并发取消通过	是
退款	全额退款、重复退款、退款查单通过	是
库存	有库存、无库存、超卖、释放场景通过	是
多商户	商户路由和数据隔离通过	是
事件总线	Outbox、Inbox、重复、重试、恢复通过	是
数据一致性	订单、支付、退款、库存无未解释差异	是
安全	支付验签、权限、租户隔离通过	是
性能	达到已确认的峰值交易负载及 SLA	是
页面体验	处理中、失败、成功等状态展示正确	否，但严重问题应阻断
9.2 上线准入的硬性要求
以下条件必须全部满足：
- P0 测试用例通过率 100%。
- 不存在未关闭的 P0、P1 缺陷。
- 所有实际支付交易均可追踪到微信支付交易号。
- 支付成功事件即使消费延迟，也能最终更新订单。
- 重复请求不会导致重复下单、支付或退款。
- 有库存商品不会超卖，无库存商品不会被错误拦截。
- 订单取消、支付成功、退款之间不存在未解释的状态冲突。
- 不同商户、租户和用户之间无越权访问。
- DLQ 和异常事件具备可查询、可恢复能力。
- 监控告警、支付查单、交易对账和故障恢复流程已验证。
特别建议： 不要将“消息最终送达”作为唯一通过条件。必须同时核对业务最终结果，例如支付成功后订单确实进入已支付状态，库存确实完成相应处理。
十、测试执行计划与责任分工
建议安排 10 个工作日完成首轮专项验证，具体时间可根据问题数量调整。
阶段	时间	重点工作	输出
1. 环境准备	第 1 天	小程序、商户、微信支付、测试数据	环境检查表
2. 主流程联调	第 2～3 天	商品、下单、支付、取消、退款	主流程测试报告
3. 多商户及库存	第 4 天	商户隔离、有库存和无库存	专项验证报告
4. 事件总线	第 5～6 天	Outbox、Inbox、重试、DLQ	事件验证报告
5. 异常并发	第 7～8 天	并发取消、重复通知、退款、故障恢复	故障演练报告
6. 回归及验收	第 9～10 天	缺陷回归、数据核对、上线评审	最终验收报告
责任分工
角色	负责事项
产品	业务规则、预期结果、验收确认
小程序研发	页面操作、接口、支付交互
商品中心研发	商品、SKU、价格、商户归属
订单中心研发	订单状态机、快照、取消
支付中心研发	微信支付、回调、查单、退款
库存研发	预占、扣减、释放、幂等
平台研发	RabbitMQ、Outbox、Inbox、重试、DLQ
测试团队	用例执行、自动化、缺陷跟踪
SRE	测试环境、监控、故障注入及恢复
十一、最终验收报告模板
建议最终验收报告采用下面的结构，方便项目经理汇总并向管理层汇报。
小程序交易平台端到端验收报告
1. 项目概况
- 验收对象：多业务、多商户交易平台
- 接入应用：小程序
- 核心服务：商品中心、订单中心、支付中心、库存服务、事件总线
- 支付渠道：微信支付
- 验收范围：商品购买、订单创建、支付、取消、退款、库存处理、多商户隔离
- 验收环境：[测试环境/预生产环境]
- 验收周期：[开始日期] 至 [结束日期]
2. 验收结果汇总
验收模块	计划用例	通过	失败	阻塞	结果
商品及下单	[ ]	[ ]	[ ]	[ ]	[ ]
微信支付	[ ]	[ ]	[ ]	[ ]	[ ]
订单取消	[ ]	[ ]	[ ]	[ ]	[ ]
退款	[ ]	[ ]	[ ]	[ ]	[ ]
库存	[ ]	[ ]	[ ]	[ ]	[ ]
多商户隔离	[ ]	[ ]	[ ]	[ ]	[ ]
事件总线	[ ]	[ ]	[ ]	[ ]	[ ]
异常与并发	[ ]	[ ]	[ ]	[ ]	[ ]
3. 核心业务闭环验证
- 商品查询及价格校验：[通过/不通过]
- 有库存商品下单及支付：[通过/不通过]
- 无库存商品下单及支付：[通过/不通过]
- 未支付订单取消及库存释放：[通过/不通过]
- 微信支付成功通知及订单状态更新：[通过/不通过]
- 全额退款及退款状态更新：[通过/不通过]
- 多商户独立交易：[通过/不通过]
4. 跨服务数据一致性
- 订单与商品快照一致性：[结果]
- 订单与支付金额一致性：[结果]
- 微信渠道与支付中心交易一致性：[结果]
- 支付与退款金额一致性：[结果]
- 订单与库存状态一致性：[结果]
- Outbox 与 Inbox 事件处理一致性：[结果]
未解决的数据差异：[数量及说明]
5. 异常与故障恢复
- 重复请求及幂等验证：[结果]
- 支付通知重复及延迟验证：[结果]
- 订单取消与支付并发验证：[结果]
- MQ 故障及恢复验证：[结果]
- 消费者异常及消息重试验证：[结果]
- DLQ 重放验证：[结果]
- 支付 UNKNOWN 主动查单验证：[结果]
6. 缺陷与遗留问题
编号	问题描述	严重程度	责任团队	解决计划	当前状态
BUG-001	[问题]	[P0/P1/P2]	[团队]	[日期]	[状态]
7. 验收结论
- [ ] 通过，可以进入上线准备
- [ ] 有条件通过，完成约定整改后进入上线准备
- [ ] 不通过，需要重新组织专项验证
验收结论说明：[填写]

产品负责人：[签字]

研发负责人：[签字]

测试负责人：[签字]

运维负责人：[签字]

项目负责人：[签字]
十二、我建议特别关注的三个潜在问题
结合这次多业务、多商户的接入目标，有三个地方值得在测试启动前重点检查。

1. 多商户支付配置是否真正打通。

很多系统在单商户测试时看起来完全正常，但接入第二个商户后，容易出现 AppID、OpenID、支付商户号、回调验签证书混用的问题。建议把双商户支付作为第一轮 P0 测试，而不是最后才验证。

2. 有库存和无库存商品是否使用了同一套错误的下单假设。

无库存商品不能被强制要求创建库存记录；有库存商品则必须保证库存预占成功后才允许进入后续支付流程。两条路径需要分别验收。

3. 支付事实和订单状态是否真正解耦。

支付中心支付成功，不代表订单中心已经消费成功。必须验证消息延迟、MQ 不可用、订单服务宕机后，交易仍然能够最终收敛。
十三、最终建议：以六条主链路作为验收门槛
本次端到端验收的六个必过场景
1. 有库存商品：下单 → 库存预占 → 微信支付 → 订单已支付。
2. 无库存商品：下单 → 微信支付 → 订单已支付。
3. 未支付订单：取消 → 订单取消 → 库存释放。
4. 已支付订单：申请退款 → 微信退款 → 订单退款状态更新。
5. 异常交易：支付成功 → MQ 故障 → 恢复消费 → 订单最终一致。
6. 多商户交易：两个业务商户独立下单、支付、退款，数据和支付配置隔离。
最终验收目标
六条链路全部通过，且异常场景和跨服务数据核对无未解决的 P0/P1 问题，才具备进入上线准备的条件。
这次验收的本质，是验证公共交易平台是否真正具备多业务接入能力，而不是只证明商品、订单、支付三个服务各自研发完成。