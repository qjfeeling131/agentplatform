package com.acme.trade.order.application.view;

import com.acme.trade.order.domain.model.OrderRefundRecord;

import java.time.Instant;

/**
 * 订单关联退款视图。
 */
public record RefundView(
        String refundNo,
        String orderNo,
        String paymentNo,
        String currency,
        long refundAmount,
        long refundedTotalAmount,
        String status,
        Instant requestedAt,
        Instant updatedAt) {

    public static RefundView from(OrderRefundRecord record) {
        return new RefundView(record.refundNo(), record.orderNo(), record.paymentNo(), record.currency(),
                record.refundAmount(), record.refundedTotalAmount(), record.status(),
                record.requestedAt(), record.updatedAt());
    }
}
