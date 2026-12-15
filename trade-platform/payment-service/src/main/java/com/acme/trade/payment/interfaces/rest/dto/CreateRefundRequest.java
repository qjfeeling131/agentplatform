package com.acme.trade.payment.interfaces.rest.dto;

import com.acme.trade.payment.application.command.CreateRefundCommand;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/**
 * 创建退款请求，金额单位：最小货币单位。
 */
public record CreateRefundRequest(
        @NotBlank @Size(max = 64) String paymentNo,
        @Min(value = 1, message = "退款金额必须大于 0") long refundAmount,
        @NotBlank @Size(max = 256) String reason) {

    public CreateRefundCommand toCommand() {
        return new CreateRefundCommand(paymentNo, refundAmount, reason);
    }
}
