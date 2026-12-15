package com.acme.trade.order.interfaces.rest.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/**
 * 取消订单请求。
 */
public record CancelOrderRequest(
        @NotBlank @Size(max = 256) String reason,
        @Size(max = 64) String operator) {
}
