package com.acme.trade.order.application.command;

import java.time.Instant;
import java.util.List;
import java.util.Objects;

/**
 * 创建订单用例入参。
 *
 * <p>appId / tenantId 由认证上下文提供，不接受请求体传入。</p>
 */
public record CreateOrderCommand(
        String bizType,
        String bizOrderNo,
        String externalUserId,
        String currency,
        long totalAmount,
        long discountAmount,
        long payableAmount,
        List<Item> items,
        Instant expireAt,
        String notifyUrl) {

    public CreateOrderCommand {
        Objects.requireNonNull(items, "items 不能为空");
        items = List.copyOf(items);
        Objects.requireNonNull(expireAt, "expireAt 不能为空");
    }

    public record Item(String bizItemId, String name, int quantity, long unitAmount, long totalAmount) {
    }
}
