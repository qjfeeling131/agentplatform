package com.acme.trade.shared.event;

import java.time.Instant;

/**
 * V1.1 统一事件信封（跨服务 MQ / 内部 HTTP 通道传输格式）。
 *
 * <p>本类型为纯 Java Record，不依赖 Jackson；JSON 编解码由 trade-event-spring 的
 * {@code EnvelopeCodec} 负责。{@code dataJson} 保存原领域事件的 JSON 文本，
 * 从而与既有扁平载荷、Outbox payload 列以及外部 Webhook body 完全兼容。</p>
 *
 * <p>字段顺序即权威契约，对应 {@code event-contracts/common/event-envelope-v1.schema.json}。</p>
 *
 * @param eventId          全局唯一事件 Id（下游幂等键）
 * @param eventType        事件类型（保持两段式命名，如 payment.succeeded）
 * @param eventVersion     事件契约版本，当前固定 1
 * @param source           来源服务（order-service / payment-service）
 * @param tenantId         租户 Id
 * @param appId            应用 Id
 * @param aggregateType    聚合类型（ORDER/PAYMENT/REFUND）
 * @param aggregateId      聚合 Id（订单号/支付号/退款号）
 * @param aggregateVersion 聚合版本（顺序与乐观并发）
 * @param occurredAt       领域事件发生时间
 * @param publishedAt      发布到总线的时间
 * @param traceId          链路追踪 Id（MDC / MQ 头透传）
 * @param correlationId    关联 Id（业务流程/长事务）
 * @param causationId      因果 Id（直接触发者 eventId）
 * @param dataJson         领域事件正文 JSON（原扁平结构，不再次转义为对象字符串）
 */
public record EventEnvelope(
        String eventId,
        String eventType,
        int eventVersion,
        String source,
        String tenantId,
        String appId,
        String aggregateType,
        String aggregateId,
        long aggregateVersion,
        Instant occurredAt,
        Instant publishedAt,
        String traceId,
        String correlationId,
        String causationId,
        String dataJson) {

    public static Builder builder() {
        return new Builder();
    }

    /**
     * 信封构造器：必填核心字段之外的元数据可链式补齐。
     */
    public static final class Builder {
        private String eventId;
        private String eventType;
        private int eventVersion = 1;
        private String source;
        private String tenantId;
        private String appId;
        private String aggregateType;
        private String aggregateId;
        private long aggregateVersion;
        private Instant occurredAt;
        private Instant publishedAt;
        private String traceId;
        private String correlationId;
        private String causationId;
        private String dataJson;

        public Builder eventId(String v) { this.eventId = v; return this; }
        public Builder eventType(String v) { this.eventType = v; return this; }
        public Builder eventVersion(int v) { this.eventVersion = v; return this; }
        public Builder source(String v) { this.source = v; return this; }
        public Builder tenantId(String v) { this.tenantId = v; return this; }
        public Builder appId(String v) { this.appId = v; return this; }
        public Builder aggregateType(String v) { this.aggregateType = v; return this; }
        public Builder aggregateId(String v) { this.aggregateId = v; return this; }
        public Builder aggregateVersion(long v) { this.aggregateVersion = v; return this; }
        public Builder occurredAt(Instant v) { this.occurredAt = v; return this; }
        public Builder publishedAt(Instant v) { this.publishedAt = v; return this; }
        public Builder traceId(String v) { this.traceId = v; return this; }
        public Builder correlationId(String v) { this.correlationId = v; return this; }
        public Builder causationId(String v) { this.causationId = v; return this; }
        public Builder dataJson(String v) { this.dataJson = v; return this; }

        public EventEnvelope build() {
            return new EventEnvelope(eventId, eventType, eventVersion, source, tenantId, appId,
                    aggregateType, aggregateId, aggregateVersion, occurredAt, publishedAt,
                    traceId, correlationId, causationId, dataJson);
        }
    }
}
