package com.acme.trade.payment.application.view;

import com.acme.trade.payment.domain.model.PaymentOrder;

import java.time.Instant;

/**
 * 支付单状态视图。
 */
public record PaymentStatusView(
        String paymentNo,
        String status,
        Instant paidAt,
        Instant updatedAt,
        boolean refundable) {

    public static PaymentStatusView from(PaymentOrder payment) {
        return new PaymentStatusView(payment.paymentNo(), payment.status().name(),
                payment.paidAt(), payment.updatedAt(), payment.refundableAmount().isPositive());
    }
}
