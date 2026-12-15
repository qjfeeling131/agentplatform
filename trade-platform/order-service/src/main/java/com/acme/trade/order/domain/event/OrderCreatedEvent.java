package com.acme.trade.order.domain.event;

import java.time.Instant;

/**
 * 订单创建事件（order.created）。
 */
public record OrderCreatedEvent(
        String eventId,
        Instant occurredAt,
        String orderNo,
        String appId,
        String tenantId,
        String bizType,
        String bizOrderNo,
        String currency,
        long totalAmount,
        long discountAmount,
        long payableAmount,
        Instant expireAt) implements OrderEvent {

    @Override
    public String eventType() {
        return "order.created";
    }
}
