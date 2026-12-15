package com.acme.trade.order.interfaces.rest.dto;

import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/**
 * 订单明细请求。
 */
public record OrderItemRequest(
        @NotBlank @Size(max = 64) String bizItemId,
        @NotBlank @Size(max = 256) String name,
        @Min(value = 1, message = "数量必须大于 0") int quantity,
        @Min(value = 0, message = "单价不能为负数") long unitAmount,
        @Min(value = 0, message = "小计不能为负数") long totalAmount) {
}
