package com.acme.trade.order.domain.model;

import java.time.Instant;
import java.util.Objects;

/**
 * 订单状态变更历史，与订单状态在同一次事务内落库，保证可审计。
 */
public record OrderStatusEntry(
        String orderNo,
        String fromStatus,
        String toStatus,
        String reason,
        String operator,
        Instant occurredAt) {

    public OrderStatusEntry {
        Objects.requireNonNull(orderNo, "orderNo 不能为空");
        Objects.requireNonNull(fromStatus, "fromStatus 不能为空");
        Objects.requireNonNull(toStatus, "toStatus 不能为空");
        Objects.requireNonNull(reason, "reason 不能为空");
        Objects.requireNonNull(operator, "operator 不能为空");
        Objects.requireNonNull(occurredAt, "occurredAt 不能为空");
    }
}
