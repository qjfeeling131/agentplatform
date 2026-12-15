package com.acme.trade.order.domain.model;

import com.acme.trade.shared.money.Money;

import java.util.Objects;

/**
 * 订单明细项（业务系统定价结果快照，订单中心不做重新定价）。
 */
public record OrderItem(String bizItemId, String name, int quantity, Money unitAmount, Money totalAmount) {

    public OrderItem {
        Objects.requireNonNull(bizItemId, "bizItemId 不能为空");
        if (bizItemId.isBlank()) {
            throw new IllegalArgumentException("bizItemId 不能为空");
        }
        Objects.requireNonNull(name, "name 不能为空");
        Objects.requireNonNull(unitAmount, "unitAmount 不能为空");
        Objects.requireNonNull(totalAmount, "totalAmount 不能为空");
        if (quantity <= 0) {
            throw new IllegalArgumentException("明细数量必须大于 0: " + quantity);
        }
        long expected = Math.multiplyExact(unitAmount.amount(), quantity);
        if (expected != totalAmount.amount()) {
            throw new IllegalArgumentException(
                    "明细金额不一致: 单价 %d × 数量 %d ≠ 小计 %d".formatted(unitAmount.amount(), quantity, totalAmount.amount()));
        }
    }
}
