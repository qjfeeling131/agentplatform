package com.acme.trade.order.domain.event;

import java.time.Instant;

/**
 * 订单支付成功事件（order.paid）。
 */
public record OrderPaidEvent(
        String eventId,
        Instant occurredAt,
        String orderNo,
        String appId,
        String tenantId,
        String currency,
        long payableAmount,
        long paidAmount,
        Instant paidAt) implements OrderEvent {

    @Override
    public String eventType() {
        return "order.paid";
    }
}
