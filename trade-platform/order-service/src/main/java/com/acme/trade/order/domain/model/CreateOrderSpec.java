package com.acme.trade.order.domain.model;

import com.acme.trade.shared.money.Money;

import java.time.Instant;
import java.util.List;
import java.util.Objects;

/**
 * 创建订单的领域入参。金额均由业务系统计算完成后传入，订单中心只做校验与快照。
 */
public record CreateOrderSpec(
        String orderNo,
        String appId,
        String tenantId,
        String bizType,
        String bizOrderNo,
        String externalUserId,
        List<OrderItem> items,
        Money totalAmount,
        Money discountAmount,
        Money payableAmount,
        Instant expireAt,
        String notifyUrl) {

    public CreateOrderSpec {
        requireText(orderNo, "orderNo");
        requireText(appId, "appId");
        requireText(tenantId, "tenantId");
        requireText(bizType, "bizType");
        requireText(bizOrderNo, "bizOrderNo");
        Objects.requireNonNull(items, "items 不能为空");
        items = List.copyOf(items);
        Objects.requireNonNull(totalAmount, "totalAmount 不能为空");
        Objects.requireNonNull(discountAmount, "discountAmount 不能为空");
        Objects.requireNonNull(payableAmount, "payableAmount 不能为空");
        Objects.requireNonNull(expireAt, "expireAt 不能为空");
    }

    private static void requireText(String value, String field) {
        if (value == null || value.isBlank()) {
            throw new IllegalArgumentException(field + " 不能为空");
        }
    }
}
