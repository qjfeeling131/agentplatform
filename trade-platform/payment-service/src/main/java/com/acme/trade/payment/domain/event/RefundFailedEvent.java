package com.acme.trade.payment.domain.event;

import java.time.Instant;

/**
 * 退款失败事件（refund.failed）。
 */
public record RefundFailedEvent(
        String eventId,
        Instant occurredAt,
        String refundNo,
        String paymentNo,
        String orderNo,
        String appId,
        String tenantId,
        String reason) implements RefundEvent {

    @Override
    public String eventType() {
        return "refund.failed";
    }
}
