package com.acme.trade.payment.domain.model;

import java.time.Instant;
import java.util.Objects;

/**
 * 退款单状态变更历史。
 */
public record RefundStatusEntry(
        String refundNo,
        String fromStatus,
        String toStatus,
        String reason,
        String operator,
        Instant occurredAt) {

    public RefundStatusEntry {
        Objects.requireNonNull(refundNo, "refundNo 不能为空");
        Objects.requireNonNull(fromStatus, "fromStatus 不能为空");
        Objects.requireNonNull(toStatus, "toStatus 不能为空");
        occurredAt = occurredAt == null ? Instant.now() : occurredAt;
    }
}
