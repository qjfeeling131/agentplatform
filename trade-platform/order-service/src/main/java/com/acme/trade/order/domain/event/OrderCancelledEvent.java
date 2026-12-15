package com.acme.trade.order.domain.event;

import java.time.Instant;

/**
 * 订单取消事件（order.cancelled）。
 */
public record OrderCancelledEvent(
        String eventId,
        Instant occurredAt,
        String orderNo,
        String appId,
        String tenantId,
        String reason,
        String operator) implements OrderEvent {

    @Override
    public String eventType() {
        return "order.cancelled";
    }
}
