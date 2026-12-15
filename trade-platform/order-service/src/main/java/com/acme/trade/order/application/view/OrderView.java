package com.acme.trade.order.application.view;

import com.acme.trade.order.domain.model.OrderItem;
import com.acme.trade.order.domain.model.TradeOrder;

import java.time.Instant;
import java.util.List;

/**
 * 订单对外视图。
 *
 * <p>金额字段均为最小货币单位 long，前端展示时按币种精度换算。</p>
 */
public record OrderView(
        String orderNo,
        String appId,
        String tenantId,
        String bizType,
        String bizOrderNo,
        String externalUserId,
        String currency,
        AmountView amount,
        String status,
        Instant expireAt,
        Instant createdAt,
        Instant updatedAt,
        Instant paidAt,
        String notifyUrl,
        List<ItemView> items) {

    public static OrderView from(TradeOrder order) {
        var amount = order.amount();
        return new OrderView(
                order.orderNo(),
                order.appId(),
                order.tenantId(),
                order.bizType(),
                order.bizOrderNo(),
                order.externalUserId(),
                amount.currency(),
                new AmountView(
                        amount.totalAmount().amount(),
                        amount.discountAmount().amount(),
                        amount.payableAmount().amount(),
                        amount.paidAmount().amount(),
                        amount.refundedAmount().amount(),
                        amount.refundableAmount().amount()),
                order.status().name(),
                order.expireAt(),
                order.createdAt(),
                order.updatedAt(),
                order.paidAt(),
                order.notifyUrl(),
                order.items().stream().map(ItemView::from).toList());
    }

    public record AmountView(
            long totalAmount,
            long discountAmount,
            long payableAmount,
            long paidAmount,
            long refundedAmount,
            long refundableAmount) {
    }

    public record ItemView(String bizItemId, String name, int quantity, long unitAmount, long totalAmount) {

        public static ItemView from(OrderItem item) {
            return new ItemView(item.bizItemId(), item.name(), item.quantity(),
                    item.unitAmount().amount(), item.totalAmount().amount());
        }
    }
}
