package com.acme.trade.payment.domain.model;

import com.acme.trade.shared.money.Money;

import java.util.Objects;

/**
 * 创建支付单的领域入参。金额来自订单中心核验结果，不接受客户端传入。
 */
public record CreatePaymentSpec(
        String paymentNo,
        String orderNo,
        String appId,
        String tenantId,
        String merchantId,
        String channelCode,
        String paymentMethod,
        Money amount,
        ClientContext clientContext) {

    public CreatePaymentSpec {
        requireText(paymentNo, "paymentNo");
        requireText(orderNo, "orderNo");
        requireText(appId, "appId");
        requireText(tenantId, "tenantId");
        requireText(merchantId, "merchantId");
        requireText(channelCode, "channelCode");
        requireText(paymentMethod, "paymentMethod");
        Objects.requireNonNull(amount, "amount 不能为空");
        clientContext = clientContext == null ? ClientContext.empty() : clientContext;
    }

    private static void requireText(String value, String field) {
        if (value == null || value.isBlank()) {
            throw new IllegalArgumentException(field + " 不能为空");
        }
    }
}
