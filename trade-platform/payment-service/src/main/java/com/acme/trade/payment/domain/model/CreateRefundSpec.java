package com.acme.trade.payment.domain.model;

import com.acme.trade.shared.money.Money;

import java.util.Objects;

/**
 * 创建退款的领域入参。
 */
public record CreateRefundSpec(
        String refundNo,
        String paymentNo,
        String orderNo,
        String appId,
        String tenantId,
        String merchantId,
        String channelCode,
        Money refundAmount,
        String reason) {

    public CreateRefundSpec {
        requireText(refundNo, "refundNo");
        requireText(paymentNo, "paymentNo");
        requireText(orderNo, "orderNo");
        requireText(appId, "appId");
        requireText(tenantId, "tenantId");
        requireText(merchantId, "merchantId");
        requireText(channelCode, "channelCode");
        Objects.requireNonNull(refundAmount, "refundAmount 不能为空");
        requireText(reason, "reason");
    }

    private static void requireText(String value, String field) {
        if (value == null || value.isBlank()) {
            throw new IllegalArgumentException(field + " 不能为空");
        }
    }
}
