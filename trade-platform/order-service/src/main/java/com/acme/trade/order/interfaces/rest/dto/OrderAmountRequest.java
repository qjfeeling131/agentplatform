package com.acme.trade.order.interfaces.rest.dto;

import jakarta.validation.constraints.Min;

/**
 * 订单金额请求，单位：最小货币单位（如分）。
 */
public record OrderAmountRequest(
        @Min(value = 0, message = "总额不能为负数") long totalAmount,
        @Min(value = 0, message = "优惠金额不能为负数") long discountAmount,
        @Min(value = 1, message = "应付金额必须大于 0") long payableAmount) {
}
