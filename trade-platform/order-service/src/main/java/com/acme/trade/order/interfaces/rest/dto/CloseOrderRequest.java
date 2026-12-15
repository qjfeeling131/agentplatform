package com.acme.trade.order.interfaces.rest.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/**
 * 关闭订单请求。
 */
public record CloseOrderRequest(@NotBlank @Size(max = 256) String reason) {
}
