package com.acme.trade.order.domain.event;

import java.time.Instant;

/**
 * 订单退款入账事件（order.refunded）。
 */
public record OrderRefundedEvent(
        String eventId,
        Instant occurredAt,
        String orderNo,
        String appId,
        String tenantId,
        String currency,
        long refundAmount,
        long refundedAmount,
        long paidAmount,
        String orderStatus) implements OrderEvent {

    @Override
    public String eventType() {
        return "order.refunded";
    }
}
