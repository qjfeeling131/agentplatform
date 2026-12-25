package com.acme.trade.event.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * V1.1 事件总线配置，前缀 {@code trade.events}。
 *
 * <p>默认 {@code mq.enabled=false}、{@code transport=http}，保证单元/上下文测试与
 * 未配置 RabbitMQ 的环境零外部依赖；compose 部署通过环境变量切换为 rabbitmq。</p>
 */
@ConfigurationProperties(prefix = "trade.events")
public class EventBusProperties {

    /** RabbitMQ 总线总开关（拓扑声明、发布器、监听器容器均以此为前提）。 */
    private Mq mq = new Mq();

    /** 服务间事件传输：http（兼容旧内部接口）或 rabbitmq。 */
    private String transport = "http";

    /** 同聚合顺序闸门：同 aggregate 前序版本未派发时不返回后续版本。 */
    private boolean orderingEnabled = true;

    /**
     * 消费侧 inbox 乱序版本闸门（EVT-011）：同一 (consumer,aggregateId) 已存在更高
     * PROCESSED 的 aggregate_version 时，后到的低版本消息在业务 Handler 之前拒绝并转入
     * 重试/DLQ。默认 true；置为 false 时完全保持旧的 (consumer,eventId) 幂等行为。
     * 配置键：{@code trade.events.version-order-check-enabled}。
     */
    private boolean versionOrderCheckEnabled = true;

    /** Outbox 抢占单批条数。 */
    private int claimBatchSize = 100;

    /** PROCESSING 锁僵死秒数，超时可被重新抢占。 */
    private int lockStaleSeconds = 120;

    /** 抢占者标识，默认主机名+进程号。 */
    private String owner = defaultOwner();

    /** 本服务 Outbox 表名（指标/运维通用查询使用），如 order_outbox_event。 */
    private String outboxTable;

    private Retry retry = new Retry();
    private Queue queue = new Queue();

    public static String defaultOwner() {
        String host;
        try {
            host = java.net.InetAddress.getLocalHost().getHostName();
        } catch (Exception e) {
            host = "unknown-host";
        }
        return host + "-" + ProcessHandle.current().pid();
    }

    public boolean isRabbitTransport() {
        return "rabbitmq".equalsIgnoreCase(transport);
    }

    public Mq getMq() { return mq; }
    public void setMq(Mq mq) { this.mq = mq; }
    public String getTransport() { return transport; }
    public void setTransport(String transport) { this.transport = transport; }
    public boolean isOrderingEnabled() { return orderingEnabled; }
    public void setOrderingEnabled(boolean orderingEnabled) { this.orderingEnabled = orderingEnabled; }
    public boolean isVersionOrderCheckEnabled() { return versionOrderCheckEnabled; }
    public void setVersionOrderCheckEnabled(boolean versionOrderCheckEnabled) {
        this.versionOrderCheckEnabled = versionOrderCheckEnabled;
    }
    public int getClaimBatchSize() { return claimBatchSize; }
    public void setClaimBatchSize(int claimBatchSize) { this.claimBatchSize = claimBatchSize; }
    public int getLockStaleSeconds() { return lockStaleSeconds; }
    public void setLockStaleSeconds(int lockStaleSeconds) { this.lockStaleSeconds = lockStaleSeconds; }
    public String getOwner() { return owner; }
    public void setOwner(String owner) { this.owner = owner; }
    public String getOutboxTable() { return outboxTable; }
    public void setOutboxTable(String outboxTable) { this.outboxTable = outboxTable; }
    public Retry getRetry() { return retry; }
    public void setRetry(Retry retry) { this.retry = retry; }
    public Queue getQueue() { return queue; }
    public void setQueue(Queue queue) { this.queue = queue; }

    public static class Mq {
        /** 是否启用 RabbitMQ 总线（默认关闭）。 */
        private boolean enabled = false;

        public boolean isEnabled() { return enabled; }
        public void setEnabled(boolean enabled) { this.enabled = enabled; }
    }

    public static class Retry {
        /** 消费失败重试调度器开关（测试可关闭）。 */
        private boolean schedulerEnabled = true;
        private long schedulerIntervalMs = 5000;
        private int batchSize = 50;
        /** 首次重试延迟（毫秒）。 */
        private long initialDelayMs = 1000;
        /** 指数倍率。 */
        private double multiplier = 2.0;
        /** 单次退避上限（毫秒）。 */
        private long maxDelayMs = 60_000;
        /** 抖动比例（0.2 = ±20%）。 */
        private double jitterRatio = 0.2;
        /** 最大尝试次数，达到后进入应用层 DLQ。 */
        private int maxAttempts = 16;

        public boolean isSchedulerEnabled() { return schedulerEnabled; }
        public void setSchedulerEnabled(boolean schedulerEnabled) { this.schedulerEnabled = schedulerEnabled; }
        public long getSchedulerIntervalMs() { return schedulerIntervalMs; }
        public void setSchedulerIntervalMs(long v) { this.schedulerIntervalMs = v; }
        public int getBatchSize() { return batchSize; }
        public void setBatchSize(int batchSize) { this.batchSize = batchSize; }
        public long getInitialDelayMs() { return initialDelayMs; }
        public void setInitialDelayMs(long v) { this.initialDelayMs = v; }
        public double getMultiplier() { return multiplier; }
        public void setMultiplier(double multiplier) { this.multiplier = multiplier; }
        public long getMaxDelayMs() { return maxDelayMs; }
        public void setMaxDelayMs(long maxDelayMs) { this.maxDelayMs = maxDelayMs; }
        public double getJitterRatio() { return jitterRatio; }
        public void setJitterRatio(double jitterRatio) { this.jitterRatio = jitterRatio; }
        public int getMaxAttempts() { return maxAttempts; }
        public void setMaxAttempts(int maxAttempts) { this.maxAttempts = maxAttempts; }
    }

    public static class Queue {
        private String orderPaymentQueue = "order.payment-events.q";
        private String paymentOrderQueue = "payment.order-events.q";
        private String dlx = "trade.dlx";
        /** quorum 初始副本组大小；本地单节点为 1，生产应为 3。 */
        private int quorumInitialGroupSize = 1;
        /** 队列类型：quorum（默认）或 classic（应急回退）。 */
        private String type = "quorum";

        public String getOrderPaymentQueue() { return orderPaymentQueue; }
        public void setOrderPaymentQueue(String v) { this.orderPaymentQueue = v; }
        public String getPaymentOrderQueue() { return paymentOrderQueue; }
        public void setPaymentOrderQueue(String v) { this.paymentOrderQueue = v; }
        public String getDlx() { return dlx; }
        public void setDlx(String dlx) { this.dlx = dlx; }
        public int getQuorumInitialGroupSize() { return quorumInitialGroupSize; }
        public void setQuorumInitialGroupSize(int v) { this.quorumInitialGroupSize = v; }
        public String getType() { return type; }
        public void setType(String type) { this.type = type; }
    }
}
