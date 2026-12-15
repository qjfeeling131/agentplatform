package com.acme.trade.payment.domain.model;

import java.util.EnumSet;

/**
 * 支付尝试状态。一次支付单可以有多条尝试记录，用于排障与对账。
 */
public enum PaymentAttemptStatus {

    CREATED,
    PAYING,
    SUCCEEDED,
    FAILED,
    UNKNOWN,
    CLOSED;

    public boolean canTransitionTo(PaymentAttemptStatus target) {
        return switch (this) {
            case CREATED -> EnumSet.of(PAYING, SUCCEEDED, FAILED, UNKNOWN, CLOSED).contains(target);
            case PAYING -> EnumSet.of(SUCCEEDED, FAILED, UNKNOWN, CLOSED).contains(target);
            case UNKNOWN -> EnumSet.of(SUCCEEDED, FAILED).contains(target);
            case FAILED, SUCCEEDED, CLOSED -> false;
        };
    }
}
