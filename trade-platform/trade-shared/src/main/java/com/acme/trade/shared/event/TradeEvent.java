package com.acme.trade.shared.event;

import java.time.Instant;

/**
 * 领域事件契约。领域事件必须携带稳定的 eventId，供下游幂等消费。
 */
public interface TradeEvent {

    String eventId();

    /**
     * 事件类型，如 order.created、payment.succeeded。
     */
    String eventType();

    String aggregateType();

    String aggregateId();

    Instant occurredAt();

    /**
     * 事件所属应用；V1.1 统一 Envelope 元数据。默认 null，由具体事件 Record 组件满足。
     */
    default String appId() {
        return null;
    }

    /**
     * 事件所属租户；V1.1 统一 Envelope 元数据。默认 null，由具体事件 Record 组件满足。
     */
    default String tenantId() {
        return null;
    }

    /**
     * 同一聚合内的单调版本号，用于顺序闸门；未显式提供时由 Outbox 写入侧按 MAX(version)+1 赋值。
     */
    default long aggregateVersion() {
        return 0L;
    }

    /**
     * 事件契约版本，默认 1；后续不兼容演进时提升。
     */
    default int eventVersion() {
        return 1;
    }

    /**
     * 事件来源服务标识，如 order-service / payment-service；默认 null，由发布侧补齐。
     */
    default String source() {
        return null;
    }

    /**
     * 链路追踪 Id；默认 null，由发布侧从 MDC 补齐。
     */
    default String traceId() {
        return null;
    }

    /**
     * 关联 Id（通常为触发该事件的上游事件 Id 或业务流程 Id）。
     */
    default String correlationId() {
        return null;
    }

    /**
     * 因果 Id（直接触发本事件的上游事件 Id）。
     */
    default String causationId() {
        return null;
    }
}
