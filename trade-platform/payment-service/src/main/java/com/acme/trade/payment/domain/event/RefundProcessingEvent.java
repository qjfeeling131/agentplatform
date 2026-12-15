package com.acme.trade.payment.domain.event;

import java.time.Instant;

/**
 * 退款处理中事件（refund.processing）。订单中心据此进入 REFUNDING。
 */
public record RefundProcessingEvent(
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
        Instant requestedAt) implements RefundEvent {

    @Override
    public String eventType() {
        return "refund.processing";
    }
}
