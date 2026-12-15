package com.acme.trade.payment.domain.model;

import java.util.EnumSet;

/**
 * 支付单状态机。
 *
 * <p>关键约定：请求超时/渠道无响应时进入 UNKNOWN，绝不能直接判定为 FAILED；
 * FAILED 后允许重新发起支付尝试（PAYING），迟到回调成功也允许从 FAILED 进入 SUCCEEDED。</p>
 */
public enum PaymentStatus {

    CREATED,
    PAYING,
    SUCCEEDED,
    FAILED,
    UNKNOWN,
    CLOSED;

    public boolean isTerminal() {
        return this == SUCCEEDED || this == CLOSED;
    }

    public boolean isRefundable() {
        return this == SUCCEEDED;
    }

    public boolean canTransitionTo(PaymentStatus target) {
        return switch (this) {
            case CREATED -> EnumSet.of(PAYING, SUCCEEDED, UNKNOWN, CLOSED).contains(target);
            case PAYING -> EnumSet.of(SUCCEEDED, FAILED, UNKNOWN, CLOSED).contains(target);
            case UNKNOWN -> EnumSet.of(SUCCEEDED, FAILED, PAYING, CLOSED).contains(target);
            case FAILED -> EnumSet.of(PAYING, SUCCEEDED, CLOSED).contains(target);
            case SUCCEEDED, CLOSED -> false;
        };
    }
}
