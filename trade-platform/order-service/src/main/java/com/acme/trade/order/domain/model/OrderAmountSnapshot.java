package com.acme.trade.order.domain.model;

import com.acme.trade.shared.error.BusinessException;
import com.acme.trade.shared.error.TradeErrorCode;
import com.acme.trade.shared.money.Money;

import java.util.Objects;

/**
 * 订单金额快照（不可变）。
 *
 * <p>不变量：</p>
 * <ul>
 *   <li>所有金额币种一致；</li>
 *   <li>totalAmount - discountAmount = payableAmount；</li>
 *   <li>paidAmount ≤ payableAmount；refundedAmount ≤ paidAmount。</li>
 * </ul>
 */
public record OrderAmountSnapshot(
        Money totalAmount,
        Money discountAmount,
        Money payableAmount,
        Money paidAmount,
        Money refundedAmount) {

    public OrderAmountSnapshot {
        Objects.requireNonNull(totalAmount, "totalAmount 不能为空");
        Objects.requireNonNull(discountAmount, "discountAmount 不能为空");
        Objects.requireNonNull(payableAmount, "payableAmount 不能为空");
        Objects.requireNonNull(paidAmount, "paidAmount 不能为空");
        Objects.requireNonNull(refundedAmount, "refundedAmount 不能为空");

        String currency = totalAmount.currency();
        if (!discountAmount.currency().equals(currency)
                || !payableAmount.currency().equals(currency)
                || !paidAmount.currency().equals(currency)
                || !refundedAmount.currency().equals(currency)) {
            throw new BusinessException(TradeErrorCode.ORDER_AMOUNT_INVALID, "订单金额币种不一致");
        }
        if (totalAmount.minus(discountAmount).amount() != payableAmount.amount()) {
            throw new BusinessException(TradeErrorCode.ORDER_AMOUNT_INVALID,
                    "订单金额不合法: 总额 %d - 优惠 %d ≠ 应付 %d"
                            .formatted(totalAmount.amount(), discountAmount.amount(), payableAmount.amount()));
        }
        if (paidAmount.isGreaterThan(payableAmount)) {
            throw new BusinessException(TradeErrorCode.ORDER_AMOUNT_INVALID,
                    "已支付金额不能大于应付金额: %d > %d".formatted(paidAmount.amount(), payableAmount.amount()));
        }
        if (refundedAmount.isGreaterThan(paidAmount)) {
            throw new BusinessException(TradeErrorCode.ORDER_AMOUNT_INVALID,
                    "已退款金额不能大于已支付金额: %d > %d".formatted(refundedAmount.amount(), paidAmount.amount()));
        }
    }

    public static OrderAmountSnapshot initial(Money totalAmount, Money discountAmount, Money payableAmount) {
        String currency = totalAmount.currency();
        return new OrderAmountSnapshot(totalAmount, discountAmount, payableAmount,
                Money.zero(currency), Money.zero(currency));
    }

    public String currency() {
        return totalAmount.currency();
    }

    public Money refundableAmount() {
        return paidAmount.minus(refundedAmount);
    }

    public OrderAmountSnapshot withPaid(Money newPaidAmount) {
        return new OrderAmountSnapshot(totalAmount, discountAmount, payableAmount, newPaidAmount, refundedAmount);
    }

    public OrderAmountSnapshot withRefunded(Money newRefundedAmount) {
        return new OrderAmountSnapshot(totalAmount, discountAmount, payableAmount, paidAmount, newRefundedAmount);
    }
}
