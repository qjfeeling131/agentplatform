package com.acme.trade.payment.application.view;

import com.acme.trade.payment.domain.model.PaymentOrder;

import java.time.Instant;

/**
 * 支付单视图。
 */
public record PaymentView(
        String paymentNo,
        String orderNo,
        String appId,
        String tenantId,
        String merchantId,
        String channelCode,
        String paymentMethod,
        String currency,
        long amount,
        long refundedAmount,
        long refundableAmount,
        String status,
        Instant paidAt,
        String failReason,
        Instant createdAt,
        Instant updatedAt) {

    public static PaymentView from(PaymentOrder payment) {
        return new PaymentView(
                payment.paymentNo(),
                payment.orderNo(),
                payment.appId(),
                payment.tenantId(),
                payment.merchantId(),
                payment.channelCode(),
                payment.paymentMethod(),
                payment.amount().currency(),
                payment.amount().amount(),
                payment.refundedAmount().amount(),
                payment.refundableAmount().amount(),
                payment.status().name(),
                payment.paidAt(),
                payment.failReason(),
                payment.createdAt(),
                payment.updatedAt());
    }
}
