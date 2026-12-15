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
}
