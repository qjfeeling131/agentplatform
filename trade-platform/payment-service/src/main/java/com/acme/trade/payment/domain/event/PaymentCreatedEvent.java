package com.acme.trade.payment.domain.event;

import java.time.Instant;

/**
 * 支付单创建事件（payment.created）。订单中心据此把订单推进到 PAYING。
 */
public record PaymentCreatedEvent(
        String eventId,
        Instant occurredAt,
        String paymentNo,
        String orderNo,
        String appId,
        String tenantId,
        String currency,
        long amount,
        String merchantId) implements PaymentEvent {

    @Override
    public String eventType() {
        return "payment.created";
    }
}
