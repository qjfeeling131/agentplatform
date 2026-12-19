package com.acme.trade.order.application.view;

import com.acme.trade.order.domain.model.TradeOrder;

import java.time.Instant;

/**
 * 订单列表行视图（扁平结构）。金额字段均为最小货币单位 long（分）。
 */
public record OrderSummaryView(
        String orderNo,
        String bizType,
        String bizOrderNo,
        String externalUserId,
        String currency,
        long totalAmount,
        long discountAmount,
        long payableAmount,
        long paidAmount,
        long refundedAmount,
        long refundableAmount,
        String status,
        Instant expireAt,
        Instant createdAt,
        Instant paidAt) {

    public static OrderSummaryView from(TradeOrder order) {
        var amount = order.amount();
        return new OrderSummaryView(
                order.orderNo(),
                order.bizType(),
                order.bizOrderNo(),
                order.externalUserId(),
                amount.currency(),
                amount.totalAmount().amount(),
                amount.discountAmount().amount(),
                amount.payableAmount().amount(),
                amount.paidAmount().amount(),
                amount.refundedAmount().amount(),
                amount.refundableAmount().amount(),
                order.status().name(),
                order.expireAt(),
                order.createdAt(),
                order.paidAt());
    }
}
