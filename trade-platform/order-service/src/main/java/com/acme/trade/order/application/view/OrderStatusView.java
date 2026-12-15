package com.acme.trade.order.application.view;

import com.acme.trade.order.domain.model.TradeOrder;

import java.time.Instant;

/**
 * 订单状态视图（轻量查询，供前端轮询）。
 */
public record OrderStatusView(
        String orderNo,
        String status,
        Instant expireAt,
        Instant updatedAt,
        boolean payable) {

    public static OrderStatusView from(TradeOrder order, Instant now) {
        return new OrderStatusView(order.orderNo(), order.status().name(), order.expireAt(),
                order.updatedAt(), order.isPayable(now));
    }
}
