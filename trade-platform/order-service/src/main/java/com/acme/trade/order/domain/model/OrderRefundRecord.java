package com.acme.trade.order.domain.model;

import java.time.Instant;
import java.util.Objects;

/**
 * 订单侧退款视图。
 *
 * <p>订单中心不直接访问支付库，退款信息通过支付中心事件异步投影到本地视图表，
 * 用于 GET /orders/{orderNo}/refunds 查询。</p>
 */
public record OrderRefundRecord(
        String refundNo,
        String orderNo,
        String paymentNo,
        String appId,
        String tenantId,
        String currency,
        long refundAmount,
        long refundedTotalAmount,
        String status,
        Instant requestedAt,
        Instant updatedAt) {

    public OrderRefundRecord {
        Objects.requireNonNull(refundNo, "refundNo 不能为空");
        Objects.requireNonNull(orderNo, "orderNo 不能为空");
        Objects.requireNonNull(paymentNo, "paymentNo 不能为空");
        Objects.requireNonNull(appId, "appId 不能为空");
        Objects.requireNonNull(tenantId, "tenantId 不能为空");
        Objects.requireNonNull(currency, "currency 不能为空");
        Objects.requireNonNull(status, "status 不能为空");
        Objects.requireNonNull(requestedAt, "requestedAt 不能为空");
        if (refundAmount <= 0) {
            throw new IllegalArgumentException("退款金额必须大于 0");
        }
        if (refundedTotalAmount < refundAmount) {
            throw new IllegalArgumentException("累计退款金额不能小于单笔退款金额");
        }
    }
}
