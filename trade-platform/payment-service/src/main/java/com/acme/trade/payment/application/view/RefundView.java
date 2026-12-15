package com.acme.trade.payment.application.view;

import com.acme.trade.payment.domain.model.RefundOrder;

import java.time.Instant;

/**
 * 退款单视图。
 */
public record RefundView(
        String refundNo,
        String paymentNo,
        String orderNo,
        String currency,
        long refundAmount,
        String status,
        String channelRefundNo,
        String failReason,
        Instant requestedAt,
        Instant finishedAt) {

    public static RefundView from(RefundOrder refund) {
        return new RefundView(refund.refundNo(), refund.paymentNo(), refund.orderNo(),
                refund.refundAmount().currency(), refund.refundAmount().amount(), refund.status().name(),
                refund.channelRefundNo(), refund.failReason(), refund.requestedAt(), refund.finishedAt());
    }
}
