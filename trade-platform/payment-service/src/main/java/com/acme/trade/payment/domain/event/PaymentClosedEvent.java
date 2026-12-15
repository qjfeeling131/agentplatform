package com.acme.trade.payment.domain.event;

import java.time.Instant;

/**
 * 支付单关闭事件（payment.closed）。
 */
public record PaymentClosedEvent(
        String eventId,
        Instant occurredAt,
        String paymentNo,
        String orderNo,
        String appId,
        String tenantId,
        String reason) implements PaymentEvent {

    @Override
    public String eventType() {
        return "payment.closed";
    }
}
