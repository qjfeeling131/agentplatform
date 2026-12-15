package com.acme.trade.payment.domain.event;

import java.time.Instant;

/**
 * 支付成功事件（payment.succeeded）。
 */
public record PaymentSucceededEvent(
        String eventId,
        Instant occurredAt,
        String paymentNo,
        String orderNo,
        String appId,
        String tenantId,
        String currency,
        long amount,
        Instant paidAt) implements PaymentEvent {

    @Override
    public String eventType() {
        return "payment.succeeded";
    }
}
