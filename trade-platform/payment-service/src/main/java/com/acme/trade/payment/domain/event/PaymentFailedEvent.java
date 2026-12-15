package com.acme.trade.payment.domain.event;

import java.time.Instant;

/**
 * 支付失败事件（payment.failed）。
 */
public record PaymentFailedEvent(
        String eventId,
        Instant occurredAt,
        String paymentNo,
        String orderNo,
        String appId,
        String tenantId,
        String reason) implements PaymentEvent {

    @Override
    public String eventType() {
        return "payment.failed";
    }
}
