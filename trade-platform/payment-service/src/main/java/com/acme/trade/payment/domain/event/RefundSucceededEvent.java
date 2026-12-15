package com.acme.trade.payment.domain.event;

import java.time.Instant;

/**
 * 退款成功事件（refund.succeeded）。
 */
public record RefundSucceededEvent(
        String eventId,
        Instant occurredAt,
        String refundNo,
        String paymentNo,
        String orderNo,
        String appId,
        String tenantId,
        String currency,
        long refundAmount,
        long refundedTotalAmount,
        Instant succeededAt) implements RefundEvent {

    @Override
    public String eventType() {
        return "refund.succeeded";
    }
}
