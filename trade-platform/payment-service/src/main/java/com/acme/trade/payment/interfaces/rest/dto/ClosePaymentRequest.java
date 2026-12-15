package com.acme.trade.payment.interfaces.rest.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/**
 * 关闭支付单请求。
 */
public record ClosePaymentRequest(@NotBlank @Size(max = 256) String reason) {
}
