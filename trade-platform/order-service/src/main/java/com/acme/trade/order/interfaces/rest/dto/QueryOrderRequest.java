package com.acme.trade.order.interfaces.rest.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/**
 * 按业务单号查询订单请求。
 */
public record QueryOrderRequest(
        @NotBlank @Size(max = 128) String bizOrderNo,
        @Size(max = 64) String bizType) {
}
