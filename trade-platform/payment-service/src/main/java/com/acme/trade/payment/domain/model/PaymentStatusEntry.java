package com.acme.trade.payment.domain.model;

import java.time.Instant;
import java.util.Objects;

/**
 * 支付单状态变更历史。
 */
public record PaymentStatusEntry(
        String paymentNo,
        String fromStatus,
        String toStatus,
        String reason,
        String operator,
        Instant occurredAt) {

    public PaymentStatusEntry {
        Objects.requireNonNull(paymentNo, "paymentNo 不能为空");
        Objects.requireNonNull(fromStatus, "fromStatus 不能为空");
        Objects.requireNonNull(toStatus, "toStatus 不能为空");
        occurredAt = occurredAt == null ? Instant.now() : occurredAt;
    }
}
