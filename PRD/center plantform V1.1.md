# **品中心、订单中心、支付中心统一事件总线实施方案 V1.1**

**本次更新目标：** 在 V1.0 基础上，结合生产级事件驱动架构实践，进一步收敛技术方案，解决消息可靠性、事件顺序、重复消费、故障恢复及后续扩展问题。

本次不是简单增加技术组件，而是减少不必要的架构复杂度，确保首期能够稳定交付，同时为后续 Kafka、实时数据分析及 AIOps 等能力保留演进空间。

## **一、架构决策结论**

**首期技术方案**

建议冻结

| 能力      | 最终选择                      |
| :------ | :------------------------ |
| 消息中间件   | RabbitMQ                  |
| 高可靠队列   | Quorum Queue              |
| 业务消息可靠性 | Transactional Outbox      |
| 消费幂等    | Inbox + 业务幂等              |
| 消息投递语义  | At-least-once             |
| 事件顺序    | aggregate\_version + 顺序控制 |
| 延迟重试    | PostgreSQL Retry Store    |
| 死信处理    | 独立 DLQ                    |
| 事件契约    | JSON Schema + Git         |
| Webhook | 独立投递服务                    |
| Kafka   | 暂不部署，按业务需要演进              |

核心原则：

1. **数据库是业务事实来源，消息队列负责传递业务变化。**
2. **允许消息重复，不允许重复产生业务结果。**
3. **不依赖消息顺序决定交易最终状态。**
4. **优先保证交易链路可靠性，不提前建设复杂事件平台。**
5. **各微服务独立管理自己的数据库和事件，不跨服务访问数据库。**

### **1.1 整体架构**

```
                    ┌─────────────────────┐
                    │   Business Clients  │
                    │  小程序 / APP / API  │
                    └──────────┬──────────┘
                               │
                     API Gateway / IAM
                               │
       ┌───────────────────────┼───────────────────────┐
       │                       │                       │
┌──────▼──────┐         ┌──────▼──────┐         ┌──────▼──────┐
│ 商品中心     │         │ 订单中心     │         │ 支付中心     │
│ Product     │         │ Order       │         │ Payment     │
├─────────────┤         ├─────────────┤         ├─────────────┤
│ Product DB  │         │ Order DB    │         │ Payment DB  │
│ Outbox      │         │ Outbox      │         │ Outbox      │
│ Inbox       │         │ Inbox       │         │ Inbox       │
└──────┬──────┘         └──────┬──────┘         └──────┬──────┘
       │                       │                       │
       └───────────────────────┼───────────────────────┘
                               │
                      Event Publisher
                               │
                     Publisher Confirm
                               │
                    ┌──────────▼──────────┐
                    │      RabbitMQ       │
                    │                     │
                    │ Product Exchange    │
                    │ Order Exchange      │
                    │ Payment Exchange    │
                    └──────────┬──────────┘
                               │
             ┌─────────────────┼─────────────────┐
             │                 │                 │
       Product Consumer  Order Consumer  Payment Consumer
             │                 │                 │
             ▼                 ▼                 ▼
          Inbox DB          Inbox DB          Inbox DB
             │                 │                 │
             ▼                 ▼                 ▼
         业务处理           业务处理           业务处理

       ┌────────────────────────────────────────┐
       │ Retry Store / DLQ / Webhook Dispatcher  │
       │ Event Monitoring / Audit / Replay       │
       └────────────────────────────────────────┘
```

说明：

- 三个业务服务独立部署、独立数据库。
- Outbox 与业务数据处于同一个数据库事务。
- Publisher 统一负责从 Outbox 发布消息。
- RabbitMQ 负责事件路由和分发。
- 各消费者维护自己的 Inbox。
- 重试、死信、Webhook 作为独立的消息治理能力，不混入交易核心状态机。

## **二、事件总线与消息路由设计**

### **2.1 Exchange 设计**

不再使用单一 Exchange 承载所有领域事件，改为按领域划分逻辑 Exchange。

| Exchange             | 类型    | 负责领域          |
| :------------------- | :---- | :------------ |
| `product.events.v1`  | Topic | 商品、SKU、定价、上下架 |
| `order.events.v1`    | Topic | 订单创建、取消、关闭、完成 |
| `payment.events.v1`  | Topic | 支付、退款、渠道交易    |
| `platform.events.v1` | Topic | 平台级通用事件，按需启用  |

以上 Exchange 在同一套 RabbitMQ 集群中，不代表部署多套消息集群。

Routing Key 统一采用：

```
{domain}.{aggregate}.{event}
```

例如：

```
product.product.published
product.sku.updated

order.order.created
order.order.cancelled
order.order.completed

payment.payment.succeeded
payment.payment.failed
payment.refund.succeeded
```

### **2.2 Queue 设计原则**

Queue 按消费者职责划分，而不是按照业务订单、租户或用户划分。

| Queue                    | 订阅事件       | 消费者职责       |
| :----------------------- | :--------- | :---------- |
| `order.payment-events.q` | payment.\* | 更新订单支付状态    |
| `payment.order-events.q` | order.\*   | 处理订单取消等支付补偿 |
| `product.order-events.q` | product.\* | 更新商品相关缓存或索引 |
| `platform.webhook.q`     | 指定业务事件     | Webhook 投递  |
| `platform.audit.q`       | 指定业务事件     | 业务事件审计      |

**重要：** 如果两个不同业务消费者都需要完整处理同一个事件，必须分别创建 Queue。不能让它们竞争消费同一个 Queue，否则其中一个消费者可能拿不到消息。

### **2.3 队列类型**

| 队列类型          | 使用场景             | 建议   |
| :------------ | :--------------- | :--- |
| Quorum Queue  | 订单、支付、退款等关键事件    | 首选   |
| Classic Queue | 非关键、允许较低可靠性要求的任务 | 按需使用 |
| Stream        | 长期事件流、大规模重放      | 后续评估 |

首期关键交易事件统一采用 Quorum Queue，避免为了少量非关键消息增加过多队列类型和运维分支。

建议 RabbitMQ 独立部署三节点集群，或优先使用满足可靠性要求的托管服务。不要与核心业务服务混装在低规格生产应用服务器上。

## **三、事件数据契约**

### **3.1 统一事件 Envelope**

所有领域事件采用统一结构，业务差异放在 `data` 中。

```
{
  "event_id": "019b1234-5678-7000-8000-000000000001",
  "event_type": "payment.payment.succeeded",
  "event_version": 1,
  "source": "payment-service",
  "tenant_id": "tenant-001",
  "app_id": "app-001",
  "biz_type": "commerce",
  "aggregate_type": "payment",
  "aggregate_id": "019b1234-5678-7000-8000-000000000002",
  "aggregate_version": 3,
  "occurred_at": "2026-12-23T06:00:00Z",
  "published_at": "2026-12-23T06:00:01Z",
  "trace_id": "trace-001",
  "correlation_id": "order-001",
  "causation_id": "event-previous-001",
  "data": {
    "payment_id": "019b1234-5678-7000-8000-000000000002",
    "order_id": "019b1234-5678-7000-8000-000000000003",
    "amount": 10000,
    "currency": "CNY",
    "payment_status": "SUCCEEDED"
  }
}
```

关键字段说明：

| 字段                 | 作用             |
| :----------------- | :------------- |
| event\_id          | 全局事件唯一标识，用于幂等  |
| event\_type        | 事件类型           |
| event\_version     | 事件契约版本         |
| aggregate\_id      | 业务聚合根 ID       |
| aggregate\_version | 聚合根事件版本，用于顺序检测 |
| tenant\_id         | 租户隔离           |
| trace\_id          | 全链路追踪          |
| correlation\_id    | 业务关联           |
| causation\_id      | 事件因果关系         |
| occurred\_at       | 业务事件发生时间       |
| data               | 业务事件数据         |

### **3.2 事件契约管理**

采用 JSON Schema + Git 管理。

```
event-contracts/
├── common/
│   └── event-envelope-v1.schema.json
├── product/
│   ├── product-published-v1.schema.json
│   └── sku-updated-v1.schema.json
├── order/
│   ├── order-created-v1.schema.json
│   └── order-cancelled-v1.schema.json
└── payment/
    ├── payment-succeeded-v1.schema.json
    └── refund-succeeded-v1.schema.json
```

管理要求：

- 事件字段新增优先采用向后兼容方式。
- 不直接修改已发布事件的语义。
- 不兼容变更升级事件版本。
- 消费者上线前执行契约兼容性测试。
- 事件中不携带银行卡号、密钥等敏感数据。
- 事件内容应控制在满足消费者处理需要的最小范围。

首期不建设独立 Schema Registry，避免增加额外服务和运维成本。

## **四、消息可靠性设计**

这是本次 V1.1 最重要的调整。采用 **Outbox + Publisher Confirm + Inbox + Manual ACK** 组成可靠消息链路。

### **4.1 Outbox：解决业务数据与事件发布的一致性**

业务服务不能采用以下方式：

```
1. 更新业务数据库
2. 提交事务
3. 发送 RabbitMQ 消息
```

因为第 2 步成功、第 3 步失败时，业务状态已经变化，但事件丢失。

正确方式：

```
BEGIN TRANSACTION

1. 更新业务表
2. 插入 outbox_event
3. COMMIT

Publisher 异步扫描 Outbox
4. 发布 RabbitMQ
5. 等待 Publisher Confirm
6. 确认成功后更新 Outbox 状态
```

这样业务状态和待发布事件在同一个数据库事务中提交。

#### **Outbox DDL**

```
CREATE TABLE outbox_event (
    id UUID PRIMARY KEY,
    event_id UUID NOT NULL UNIQUE,
    event_type VARCHAR(150) NOT NULL,
    aggregate_type VARCHAR(80) NOT NULL,
    aggregate_id UUID NOT NULL,
    aggregate_version BIGINT NOT NULL,
    exchange_name VARCHAR(150) NOT NULL,
    routing_key VARCHAR(200) NOT NULL,
    payload JSONB NOT NULL,

    status VARCHAR(20) NOT NULL DEFAULT 'PENDING',
    retry_count INT NOT NULL DEFAULT 0,
    next_retry_at TIMESTAMPTZ,
    locked_at TIMESTAMPTZ,
    locked_by VARCHAR(100),

    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    published_at TIMESTAMPTZ,
    last_error TEXT,

    CONSTRAINT uk_outbox_aggregate_version
        UNIQUE (aggregate_type, aggregate_id, aggregate_version),

    CONSTRAINT ck_outbox_status
        CHECK (status IN (
            'PENDING', 'PROCESSING', 'PUBLISHED', 'FAILED'
        ))
);

CREATE INDEX idx_outbox_pending
ON outbox_event (created_at)
WHERE status IN ('PENDING', 'PROCESSING');

CREATE INDEX idx_outbox_retry
ON outbox_event (next_retry_at)
WHERE status = 'PENDING';
```

说明：

- `event_id` 全局唯一。
- `aggregate_version` 用于事件顺序控制。
- `PROCESSING` 需要超时回收，防止 Publisher 异常退出后记录永久锁定。
- 已发布事件应按保留策略归档或清理，不能无限增长。
- 唯一约束需结合业务聚合根版本生成逻辑，不能简单假设每个数据库表都只产生一种事件。

#### **Publisher 实现规则**

1. 使用 `SELECT ... FOR UPDATE SKIP LOCKED` 抢占待发布事件。
2. 先在短事务中完成记录抢占。
3. 在数据库事务外发送 RabbitMQ 消息。
4. 使用异步 Publisher Confirm，避免每条消息同步等待。
5. Confirm 成功后更新 `PUBLISHED`。
6. Confirm 失败或结果未知，使用原 `event_id` 重发。
7. 对不可路由消息启用 `mandatory` 并处理 Return。
8. 超时的 `PROCESSING` 记录允许重新抢占。

**特别注意：** Publisher Confirm 丢失并不意味着消息一定没有发布成功。重发可能产生重复消息，因此必须保持相同 `event_id`，由消费者幂等处理。

### **4.2 事件顺序控制**

V1.0 的 `SKIP LOCKED` 方案需要补充一个关键限制：

> `SKIP LOCKED` 解决多 Publisher 并发抢占问题，但不保证同一聚合根的事件按顺序发布。

例如：

```
订单 Order-001

事件 V1：订单创建
事件 V2：订单取消
```

如果两个 Publisher 并行处理，可能发生：

```
V2 先发布
V1 后发布
```

这会导致消费者先收到取消，再收到创建。

V1.1 采用以下组合方案：

| 控制层       | 处理方式                             |
| :-------- | :------------------------------- |
| 事件生成      | 同一聚合根事务内递增 aggregate\_version    |
| Publisher | 同一 aggregate\_id 同时只允许一个未完成的发布事件 |
| 消费者       | 检查 aggregate\_version            |
| 版本缺失      | 暂停该聚合根后续处理，查询业务事实或补偿             |
| 最终裁决      | 以业务服务数据库和状态机为准                   |

建议首期采用轻量实现：

- Publisher 按聚合根分片，例如通过 `hash(aggregate_id)` 分配发布工作线程。
- 每个聚合根按版本递增发布。
- 未完成的前序事件不得被后续事件越过。
- 消费者检测到版本跳跃时，不直接把消息标记为业务成功。

对于支付、退款等交易事件，仍然不能依赖消息顺序决定最终交易状态。

### **4.3 Inbox：解决重复消费**

每个消费者在自己的业务数据库维护 Inbox 表。

```
CREATE TABLE inbox_event (
    id UUID PRIMARY KEY,
    consumer_name VARCHAR(100) NOT NULL,
    event_id UUID NOT NULL,
    event_type VARCHAR(150) NOT NULL,
    aggregate_id UUID,
    aggregate_version BIGINT,
    status VARCHAR(20) NOT NULL DEFAULT 'PROCESSING',
    received_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    processed_at TIMESTAMPTZ,
    error_message TEXT,

    CONSTRAINT uk_inbox_consumer_event
        UNIQUE (consumer_name, event_id)
);

CREATE INDEX idx_inbox_status
ON inbox_event (status, received_at);
```

消费者处理逻辑：

```
接收消息
    │
    ▼
开启本地数据库事务
    │
    ▼
插入 Inbox
    │
    ├── event_id 已存在
    │      └── ACK，结束
    │
    ▼
执行本地业务处理
    │
    ├── 成功
    │      ├── Inbox 标记成功
    │      └── COMMIT
    │
    └── 失败
           └── ROLLBACK
                  │
                  ▼
             进入重试处理
```

**ACK 时机：** 本地业务事务提交成功之后再 ACK。

如果业务处理成功，但 ACK 丢失，RabbitMQ 会重新投递，Inbox 唯一约束可以避免重复产生业务结果。

需要注意：Inbox 只能保证本地数据库事务的幂等。如果消费者还要调用外部支付渠道或第三方接口，必须额外使用外部接口幂等键、调用记录和结果核查，不能认为本地事务回滚就能撤销外部操作。

### **4.4 消息投递语义**

首期明确采用：

At-least-once

即至少投递一次，不承诺 Exactly-once。

| 场景                   | 处理结果       |
| :------------------- | :--------- |
| 消息成功发布               | 消费者正常处理    |
| Publisher Confirm 丢失 | 可能重复发布     |
| Consumer ACK 丢失      | 可能重复消费     |
| 消费者处理成功后崩溃           | 消息可能重新投递   |
| 重复事件到达               | Inbox 幂等拦截 |

工程目标不是消灭所有重复消息，而是确保重复消息不会重复扣款、重复退款、重复创建订单等。

## **五、失败重试与 DLQ 设计**

V1.0 的重试设计包含 RabbitMQ Retry Queue、DLX、PostgreSQL Retry Store、Scheduler 等多个环节。首期不建议全部叠加。

V1.1 收敛为：

**RabbitMQ + PostgreSQL 延迟重试表 + 独立 DLQ。**

### **5.1 错误分类**

| 错误类型 | 示例            | 处理策略             |
| :--- | :------------ | :--------------- |
| 临时错误 | 数据库短暂不可用、下游超时 | 延迟重试             |
| 限流错误 | 第三方 API 限流    | 按 Retry-After 延迟 |
| 业务拒绝 | 订单已取消、状态不允许   | 业务处理，不盲目重试       |
| 数据错误 | 必填字段缺失、事件格式错误 | 进入 DLQ           |
| 契约错误 | 不兼容事件版本       | 隔离并告警            |
| 权限错误 | 租户无权访问        | 拒绝处理并记录安全审计      |

### **5.2 Retry Store DDL**

```
CREATE TABLE event_retry (
    id UUID PRIMARY KEY,
    event_id UUID NOT NULL,
    consumer_name VARCHAR(100) NOT NULL,
    event_payload JSONB NOT NULL,

    retry_count INT NOT NULL DEFAULT 0,
    max_retry_count INT NOT NULL DEFAULT 10,
    next_retry_at TIMESTAMPTZ NOT NULL,

    status VARCHAR(20) NOT NULL DEFAULT 'PENDING',
    last_error TEXT,

    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),

    CONSTRAINT uk_event_retry_consumer
        UNIQUE (event_id, consumer_name)
);

CREATE INDEX idx_event_retry_due
ON event_retry (next_retry_at)
WHERE status = 'PENDING';
```

重试时间建议采用指数退避，并增加随机抖动：

```
第 1 次：5 秒
第 2 次：15 秒
第 3 次：45 秒
第 4 次：2 分钟
第 5 次：5 分钟
后续：逐步增加，设置最大间隔
```

具体重试上限和最大间隔应按业务 SLA 配置，不宜所有消费者使用同一个固定参数。

### **5.3 重试执行流程**

```
Consumer 处理失败
       │
       ▼
判断错误类型
       │
       ├── 永久错误
       │      └── 写入 DLQ
       │
       └── 临时错误
              │
              ▼
       写入 event_retry
              │
              ▼
       ACK 原始 RabbitMQ 消息
              │
              ▼
       Retry Scheduler 扫描到期记录
              │
              ▼
       重新投递 RabbitMQ
              │
              ▼
       消费者再次处理
              │
       ┌──────┴──────┐
       ▼             ▼
      成功           失败
       │             │
       ▼             ▼
    标记完成       继续重试
```

这里的关键点是：**重试记录必须先可靠写入消费者数据库，再 ACK 原始消息。**

如果重试记录写入失败，则不能 ACK 原始消息，否则可能丢失事件。

### **5.4 DLQ 处理机制**

DLQ 不是消息垃圾桶，而是需要具备审计和恢复能力的异常事件池。

每条 DLQ 记录至少保留：

- 原始 event\_id。
- 消费者名称。
- 原始事件内容。
- 失败原因。
- 失败时间。
- 重试次数。
- 人工处理人。
- 恢复操作记录。

恢复时应支持：

1. 修复数据后重新投递。
2. 修复消费者逻辑后重新投递。
3. 标记为业务无需处理并保留审计记录。
4. 指定消费者进行单条或批量重放。

不允许通过直接修改 RabbitMQ 队列内容来完成业务修复。

**Quorum Queue 特别注意：** RabbitMQ 的死信转发默认可靠性语义并非天然等于至少一次。若使用 Quorum Queue 的 DLX，需要明确配置并验证 at-least-once dead-lettering；首期方案尽量由应用层显式管理重试和失败记录，避免把可靠性寄托在默认 DLX 行为上。

## **六、交易状态与补偿机制**

消息总线只负责传播状态变化，不负责裁决交易结果。

### **6.1 订单与支付的边界**

| 业务对象 | 事实来源 | 负责内容           |
| :--- | :--- | :------------- |
| 商品   | 商品中心 | 商品、SKU、价格、上下架  |
| 订单   | 订单中心 | 订单状态、订单金额、订单快照 |
| 支付   | 支付中心 | 支付单、渠道交易、支付结果  |
| 退款   | 支付中心 | 退款单、退款渠道结果     |
| 库存   | 库存中心 | 库存占用、释放、扣减     |

### **6.2 取消与支付成功竞争**

这是交易链路必须重点测试的场景。

```
             用户发起订单取消
                    │
                    ▼
              订单中心 CAS
                    │
          ┌─────────┴─────────┐
          │                   │
       取消成功             支付已成功
          │                   │
          ▼                   ▼
     订单取消状态          订单支付状态
          │
          ▼
    通知支付中心
          │
          ▼
   查询渠道实际支付结果
          │
     ┌────┴────┐
     │         │
  未支付      已支付
     │         │
     ▼         ▼
  关闭支付   发起退款/撤销
```

关键规则：

- 订单中心通过状态机和 CAS 进行状态裁决。
- 支付中心以渠道交易事实和自身数据库记录为准。
- 订单取消事件到达支付中心后，不能直接认定渠道未支付。
- 如果渠道已支付，必须保留支付成功事实，并启动退款或撤销补偿。
- 退款成功必须以渠道结果核实为准。

### **6.3 支付 UNKNOWN 状态**

支付请求超时不能直接判断支付失败。

建议状态流转：

```
INIT
  │
  ▼
PROCESSING
  │
  ├── 渠道确认成功 ──> SUCCEEDED
  │
  ├── 渠道确认失败 ──> FAILED
  │
  └── 渠道结果未知 ──> UNKNOWN
                            │
                            ▼
                       主动查单
                            │
                  ┌─────────┼─────────┐
                  ▼         ▼         ▼
               SUCCEEDED  FAILED   UNKNOWN
```

UNKNOWN 状态由支付中心的查单任务负责持续核实，MQ 消息只是状态通知，不作为最终支付事实。

## **七、Webhook 独立投递设计**

Webhook 面向外部业务系统提供事件通知能力，与内部 RabbitMQ 消费机制分开管理。

### **7.1 整体流程**

```
业务事件产生
     │
     ▼
Webhook Dispatcher
     │
     ▼
读取订阅配置
     │
     ▼
生成投递任务
     │
     ▼
签名并发送 HTTP 请求
     │
     ├── 2xx：投递成功
     │
     └── 非 2xx / 超时
              │
              ▼
          延迟重试
              │
              ▼
          超限进入失败队列
```

### **7.2 安全机制**

| 机制    | 实施要求            |
| :---- | :-------------- |
| 请求签名  | HMAC-SHA256     |
| 时间戳   | 防止过期请求          |
| 随机数   | nonce，配合接收端防重放  |
| 事件 ID | event\_id，全局幂等  |
| 密钥管理  | 独立管理、加密存储、支持轮换  |
| HTTPS | 强制 HTTPS        |
| 请求超时  | 可配置，设置合理上限      |
| 访问审计  | 记录目标地址、响应码、投递结果 |

Webhook 请求示例：

```
POST /webhooks/payment-events
Content-Type: application/json
X-Event-Id: 019b1234-5678-7000-8000-000000000001
X-Event-Timestamp: 1798000000
X-Event-Signature: sha256=xxxxxxxx
```

签名建议基于原始请求体、时间戳和 nonce 生成，双方明确统一签名串格式。

**特别强调：** Webhook 返回 HTTP 2xx 只代表接收方确认收到请求，不代表支付成功。支付结果仍以支付中心为准。

## **八、Kafka 演进方案**

首期不部署 Kafka，不为未来可能出现的需求提前引入第二套消息基础设施。

### **8.1 RabbitMQ 与 Kafka 的定位**

| 维度    | RabbitMQ    | Kafka       |
| :---- | :---------- | :---------- |
| 核心定位  | 消息路由与异步任务   | 分布式事件流      |
| 典型场景  | 业务事件通知、异步处理 | 大规模事件流、数据分析 |
| 消费模型  | Queue 竞争消费  | Topic 分区消费  |
| 历史重放  | 需要应用层支持     | 原生支持保留期内重放  |
| 运维复杂度 | 相对较低        | 相对较高        |
| 首期适用性 | 高           | 暂不需要        |

### **8.2 Kafka 引入触发条件**

建议满足以下一种或多种条件后再立项评估：

1. 需要将大量业务事件持续同步到数据平台。
2. 需要多个独立消费者长期读取同一事件流。
3. 需要基于历史事件进行大规模重新计算。
4. 引入 Flink、ClickHouse 等实时计算或分析链路。
5. RabbitMQ 已无法经济地满足吞吐量、积压或消费模型要求。

不要仅因为业务服务数量增加，就直接引入 Kafka。

### **8.3 后续演进架构**

```
商品中心 / 订单中心 / 支付中心
              │
          Outbox
              │
          RabbitMQ
              │
       Event Bridge
              │
           Kafka
              │
      ┌───────┼────────┐
      ▼       ▼        ▼
    Flink  ClickHouse  数据平台
```

Bridge 只转发选定事件，不默认全量复制。

由于 RabbitMQ 和 Kafka 之间没有天然的跨系统原子事务，Bridge 必须支持重复投递、断点续传、失败重试和目标端幂等。

**后续如果 Kafka 成为全域事件流主干，应重新评估整体事件架构，而不是无条件叠加两套主干。**

## **九、监控、审计与运营管理**

首期不建设独立 EventOps 门户，但必须具备基础监控、审计、异常恢复能力。

### **9.1 监控指标**

| 监控对象     | 核心指标               | 告警关注点    |
| :------- | :----------------- | :------- |
| RabbitMQ | Ready、Unacked      | 积压持续增长   |
| RabbitMQ | Consumer Count     | 消费者异常下线  |
| RabbitMQ | Publish Rate       | 发布量异常    |
| RabbitMQ | Confirm Latency    | 确认延迟升高   |
| Outbox   | Pending Count      | 待发布事件堆积  |
| Outbox   | Oldest Event Age   | 最老事件等待时间 |
| Inbox    | Processing Failure | 消费失败率    |
| Retry    | Retry Count        | 重试次数异常   |
| DLQ      | DLQ Size           | 死信持续增长   |
| Payment  | UNKNOWN Count      | 支付结果长期未知 |
| Webhook  | Failure Rate       | 外部通知失败率  |

这里特别建议关注 **消息年龄**，不能只关注队列积压数量。

例如，队列只有 100 条消息，但最老消息已经积压 30 分钟，可能比 10,000 条刚刚进入队列的消息更值得告警。

### **9.2 日志与链路追踪**

统一采用：

- OpenTelemetry：Trace 上下文传播。
- Prometheus：指标采集。
- Grafana：监控展示。
- Elasticsearch：日志检索。
- Jaeger：分布式链路追踪。

对于 Elasticsearch 和 Jaeger 的使用，应根据实际版本、部署模式及商业许可进行核验，不能只根据项目名称判断其全部组件的许可边界。

### **9.3 EventOps 首期能力**

首期通过基础运维接口和监控面板满足以下需求：

- 查看事件发布状态。
- 查看消费成功、失败和重试记录。
- 查询 DLQ 事件。
- 按 event\_id 查询事件链路。
- 人工触发单条事件重放。
- 查看 Webhook 投递记录。
- 查看事件处理审计记录。

暂不建设完整事件运营门户，避免基础设施建设超过当前业务收益。

## **十、故障恢复设计**

| 故障场景            | 系统处理                       | 恢复措施           |
| :-------------- | :------------------------- | :------------- |
| RabbitMQ 不可用    | 业务事务正常写入 Outbox            | MQ 恢复后补发       |
| Publisher 崩溃    | Outbox 保留待发布记录             | 超时回收并重新发布      |
| Confirm 丢失      | 可能重复发布                     | 同 event\_id 重发 |
| Consumer 崩溃     | 未 ACK 消息重新投递               | Inbox 幂等       |
| Consumer DB 不可用 | 不 ACK 原消息                  | 恢复后重新消费        |
| 消息处理失败          | 进入延迟重试                     | 到期重新投递         |
| 消息无法处理          | 进入 DLQ                     | 修复后人工重放        |
| MQ 单节点故障        | Quorum Queue 维持可用性，取决于剩余副本 | 恢复节点并检查集群状态    |
| 支付渠道超时          | 支付状态进入 UNKNOWN             | 主动查单           |
| Webhook 接收方故障   | 独立重试                       | 恢复后继续投递        |

### **MQ 故障恢复步骤**

1. 检查 RabbitMQ 集群节点、Quorum 状态及队列健康情况。
2. 检查 Outbox 最老待发布事件的时间和数量。
3. 恢复 Publisher，确认发布链路正常。
4. 分批恢复 Consumer，避免下游系统瞬时过载。
5. 检查 Retry Store 和 DLQ 是否存在未恢复事件。
6. 对支付 UNKNOWN 记录执行主动查单。
7. 执行订单与支付状态核对。
8. 确认事件积压恢复到正常水平后关闭故障。

不要在 MQ 恢复后同时放开全部积压消息。应通过消费者并发数、Prefetch 和发布速率控制恢复流量。

## **十一、微服务工程结构**

建议把事件基础能力做成可复用的内部组件，但不要把业务事件处理逻辑全部塞进公共 SDK。

```
platform/
├── platform-common/
│   ├── common-core/
│   ├── common-security/
│   ├── common-tracing/
│   └── common-json/
│
├── platform-event/
│   ├── event-contract/
│   ├── event-core/
│   ├── event-rabbitmq/
│   ├── event-outbox/
│   ├── event-inbox/
│   ├── event-retry/
│   └── event-test/
│
├── product-service/
│   ├── product-api/
│   ├── product-application/
│   ├── product-domain/
│   ├── product-infrastructure/
│   └── product-bootstrap/
│
├── order-service/
│   ├── order-api/
│   ├── order-application/
│   ├── order-domain/
│   ├── order-infrastructure/
│   └── order-bootstrap/
│
├── payment-service/
│   ├── payment-api/
│   ├── payment-application/
│   ├── payment-domain/
│   ├── payment-infrastructure/
│   └── payment-bootstrap/
│
└── webhook-service/
    ├── webhook-api/
    ├── webhook-application/
    ├── webhook-domain/
    ├── webhook-infrastructure/
    └── webhook-bootstrap/
```

### **组件职责**

| 组件             | 职责                                |
| :------------- | :-------------------------------- |
| event-contract | 统一事件结构、契约定义                       |
| event-core     | 事件基础模型、序列化、上下文                    |
| event-rabbitmq | Exchange、Queue、Publisher、Consumer |
| event-outbox   | Outbox 持久化与发布                     |
| event-inbox    | 消费幂等和处理状态                         |
| event-retry    | 延迟重试和异常处理                         |
| event-test     | 事件契约、幂等和故障测试                      |

`platform-event` 只负责基础技术能力。商品、订单、支付领域事件的产生及消费规则仍由各自服务负责。

## **十二、研发实施计划**

建议按 6 周完成首期建设。三个业务服务可以并行接入，但事件基础能力必须先形成统一规范。

| 阶段 | 时间     | 核心任务                             | 交付物           |
| :- | :----- | :------------------------------- | :------------ |
| W1 | 基础设施   | RabbitMQ 部署、权限、Exchange、Queue    | MQ 环境及部署配置    |
| W2 | 事件基础能力 | Envelope、Schema、Outbox、Publisher | 事件 SDK、Outbox |
| W3 | 消费基础能力 | Inbox、幂等、版本控制、ACK                | Consumer SDK  |
| W4 | 业务接入   | 商品、订单、支付事件接入                     | 三服务事件集成       |
| W5 | 异常治理   | Retry Store、DLQ、Webhook          | 异常处理及恢复机制     |
| W6 | 生产验收   | 监控、压测、故障演练、安全测试                  | 验收报告、上线方案     |

### **12.1 研发任务分工**

| 研发模块        | 主要工作                  | 责任团队       |
| :---------- | :-------------------- | :--------- |
| MQ 基础设施     | 集群、权限、拓扑、监控           | 平台基础设施     |
| Event SDK   | 事件模型、序列化、上下文          | 平台研发       |
| Outbox      | DDL、Publisher、Confirm | 平台研发       |
| Inbox       | 幂等、事务、ACK             | 平台研发       |
| 商品事件        | 发布、下架、SKU 更新          | 商品中心       |
| 订单事件        | 创建、取消、完成              | 订单中心       |
| 支付事件        | 支付成功、失败、退款            | 支付中心       |
| Retry / DLQ | 延迟重试、失败恢复             | 平台研发       |
| Webhook     | 订阅、签名、投递、重试           | 平台研发       |
| 测试与验收       | 集成、压测、故障演练            | 测试 + 各服务研发 |

## **十三、生产验收标准**

建议把验收划分为五个方面。

### **13.1 消息可靠性**

- 业务事务提交后，事件不会因 MQ 暂时不可用而丢失。
- Publisher Confirm 成功后，Outbox 状态正确更新。
- Confirm 丢失时，使用相同 event\_id 重发。
- Consumer ACK 丢失时，不会重复产生业务结果。
- Outbox PROCESSING 超时能够自动恢复。
- 消费者数据库故障时，不提前 ACK 原消息。

### **13.2 事件顺序与幂等**

- 同一 aggregate\_id 的事件版本递增。
- 同一聚合根的事件不会被 Publisher 越序发布。
- 消费者能够识别重复 event\_id。
- 消费者能够识别 aggregate\_version 版本跳跃。
- 不同消费者能够独立订阅同一事件。
- 不同租户之间不存在越权消费和数据泄漏。

### **13.3 交易一致性**

- 订单取消与支付成功并发时，状态机能够正确裁决。
- 支付 UNKNOWN 能够主动查单。
- 渠道已支付但订单取消时，能够启动退款或撤销补偿。
- 支付、退款事实不会因为重复事件被重复记账。
- 事件通知失败不影响支付中心保存交易事实。

### **13.4 故障恢复**

- RabbitMQ 不可用时，Outbox 能持续保存待发布事件。
- MQ 恢复后，待发布事件能够分批补发。
- 临时错误能够按策略延迟重试。
- 永久错误能够进入 DLQ。
- DLQ 支持查询、审计和人工重放。
- 重放不会造成重复扣款、退款或订单创建。

### **13.5 性能与运营**

建议在正式压测前冻结目标负载，不能凭空设定生产吞吐量指标。验收时至少明确：

| 指标    | 验收要求                   |
| :---- | :--------------------- |
| 消息吞吐  | 达到业务峰值预估及安全余量          |
| 消息延迟  | 满足各类业务事件 SLA           |
| 消费积压  | 峰值后可在约定时间内恢复           |
| 重复消费  | 不产生重复业务结果              |
| MQ 故障 | 业务事件可持久化，恢复后可补发        |
| 监控告警  | 关键异常可发现、可定位            |
| 事件追踪  | 能通过 event\_id 查询完整处理链路 |

## **十四、V1.0 到 V1.1 的主要变更**

| 调整项       | V1.0                 | V1.1                          |
| :-------- | :------------------- | :---------------------------- |
| Exchange  | 单一主 Exchange         | 按领域划分逻辑 Exchange              |
| Publisher | Outbox + SKIP LOCKED | 增加同聚合根顺序控制                    |
| 消费幂等      | Inbox                | 明确 Inbox 事务与 ACK 边界           |
| 消息顺序      | 版本字段                 | 版本字段 + Publisher 顺序控制 + 消费者检测 |
| 重试        | 多层重试组件               | PostgreSQL 延迟重试 + DLQ         |
| DLX       | 作为异常处理路径             | 不依赖默认 DLX 可靠性                 |
| Queue     | 统一倾向 Quorum          | 关键交易队列使用 Quorum               |
| Webhook   | 消息消费附属能力             | 独立投递、签名、审计及重试                 |
| Kafka     | 预留 Bridge            | 明确触发条件，只同步选定事件                |
| EventOps  | 独立运营平台设想             | 首期基础监控、审计和重放能力                |

## **十五、最终需要冻结的架构决策**

在进入正式研发之前，建议完成以下决策冻结：

**架构决策冻结清单**

0/9 已确认

**RabbitMQ 部署方式**

优先托管服务；自建采用独立三节点集群。

**RabbitMQ 版本及云区域**

根据实际部署环境确定，并核验版本兼容性。

**队列及事件清单**

冻结首期事件类型、消费者、Queue 和路由关系。

**事件保留策略**

明确 Outbox、Inbox、Retry、DLQ 的保留及归档周期。

**重试策略**

明确不同消费者的最大次数、最大间隔及异常升级机制。

**事件顺序策略**

冻结 aggregate\_version 生成规则及 Publisher 分片策略。

**支付查单机制**

明确 UNKNOWN 查单周期、最大核查时间和人工介入条件。

**Webhook SLA**

明确投递超时、重试策略、签名和接收端幂等要求。

**事件重放权限**

明确操作权限、审批要求和审计规则。

## **十六、最终架构建议**

从整体交易平台建设角度，我建议最终采用以下分层：

```
                统一业务接入层
                       │
             ┌─────────┴─────────┐
             │                   │
          商品中心             交易中心
                                │
                         ┌──────┴──────┐
                         │             │
                       订单中心       支付中心
                         │             │
                         └──────┬──────┘
                                │
                         事件基础设施
                                │
                   Outbox / RabbitMQ / Inbox
                                │
                  ┌─────────────┼────────────┐
                  │             │            │
                Webhook      业务通知      异步任务
                  │             │            │
                  └─────────────┴────────────┘
                                │
                       监控 / 审计 / 重放
```

**我的最终判断：**

这套 V1.1 方案可以作为当前商品中心、订单中心、支付中心的统一事件总线建设基线。

但有三个实施原则必须坚持：

1. **可靠性优先于组件数量。** Outbox、Inbox、状态机、幂等和补偿是核心，不能用增加 MQ 组件代替业务一致性设计。
2. **公共能力统一，领域逻辑独立。** 事件 SDK 可以复用，但订单、支付、商品的业务状态转换不能被抽象成一个通用事件处理框架。
3. **先把交易闭环跑通，再做事件平台扩展。** 首期 RabbitMQ 足够支撑当前建设，不必同步建设 Kafka、独立 Schema Registry 和完整 EventOps 平台。
