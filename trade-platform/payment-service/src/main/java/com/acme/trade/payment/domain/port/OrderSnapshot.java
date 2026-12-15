package com.acme.trade.payment.domain.port;

import java.time.Instant;

/**
 * 订单中心返回的订单快照，是支付金额的唯一可信来源。
 */
public record OrderSnapshot(
        String orderNo,
        String appId,
        String tenantId,
        String currency,
        long payableAmount,
        long paidAmount,
        long refundedAmount,
        String status,
        Instant expireAt) {

    public boolean isPayable() {
        return "CREATED".equals(status) || "PAYING".equals(status);
    }
}
