package com.acme.trade.order.domain.model;

import java.util.EnumSet;

/**
 * 订单状态机定义。
 *
 * <pre>
 * CREATED ──▶ PAYING ──▶ PAID ──▶ PARTIALLY_REFUNDED ──▶ REFUNDED
 *    │           │          └────▶ REFUNDING ──▶ PARTIALLY_REFUNDED / REFUNDED
 *    ├──▶ CANCELLED（未支付可取消）
 *    └──▶ CLOSED（超时关闭）
 * </pre>
 *
 * <p>仲裁规则：PAID 之后不允许取消；已取消/已关闭订单不会再接受支付成功，需进入人工仲裁。</p>
 */
public enum OrderStatus {

    CREATED,
    PAYING,
    PAID,
    PARTIALLY_REFUNDED,
    REFUNDING,
    REFUNDED,
    CANCELLED,
    CLOSED;

    public boolean isTerminal() {
        return this == REFUNDED || this == CANCELLED || this == CLOSED;
    }

    public boolean isPaid() {
        return this == PAID || this == PARTIALLY_REFUNDED || this == REFUNDING || this == REFUNDED;
    }

    public boolean canTransitionTo(OrderStatus target) {
        return switch (this) {
            case CREATED -> EnumSet.of(PAYING, PAID, CANCELLED, CLOSED).contains(target);
            case PAYING -> EnumSet.of(PAID, CANCELLED).contains(target);
            case PAID -> EnumSet.of(PARTIALLY_REFUNDED, REFUNDING, REFUNDED).contains(target);
            case PARTIALLY_REFUNDED -> EnumSet.of(PARTIALLY_REFUNDED, REFUNDING, REFUNDED).contains(target);
            case REFUNDING -> EnumSet.of(PARTIALLY_REFUNDED, REFUNDED).contains(target);
            case REFUNDED, CANCELLED, CLOSED -> false;
        };
    }
}
