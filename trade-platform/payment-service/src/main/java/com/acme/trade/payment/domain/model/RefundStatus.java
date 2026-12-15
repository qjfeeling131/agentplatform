package com.acme.trade.payment.domain.model;

import java.util.EnumSet;

/**
 * 退款单状态机。
 */
public enum RefundStatus {

    CREATED,
    PROCESSING,
    SUCCEEDED,
    FAILED,
    CLOSED;

    public boolean isTerminal() {
        return this == SUCCEEDED || this == FAILED || this == CLOSED;
    }

    public boolean canTransitionTo(RefundStatus target) {
        return switch (this) {
            case CREATED -> EnumSet.of(PROCESSING, SUCCEEDED, FAILED, CLOSED).contains(target);
            case PROCESSING -> EnumSet.of(SUCCEEDED, FAILED).contains(target);
            case FAILED -> EnumSet.of(CLOSED).contains(target);
            case SUCCEEDED, CLOSED -> false;
        };
    }
}
