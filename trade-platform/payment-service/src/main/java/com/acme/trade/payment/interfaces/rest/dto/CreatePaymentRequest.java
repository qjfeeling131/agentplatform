package com.acme.trade.payment.interfaces.rest.dto;

import com.acme.trade.payment.application.command.CreatePaymentCommand;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/**
 * 创建支付单请求。
 *
 * <p>注意：请求体不包含金额，支付金额由服务端向订单中心核验。</p>
 */
public record CreatePaymentRequest(
        @NotBlank @Size(max = 64) String orderNo,
        @NotBlank @Size(max = 32) String channelCode,
        @NotBlank @Size(max = 32) String paymentMethod,
        @Size(max = 32) String terminal,
        @Size(max = 128) String openid,
        @Size(max = 64) String clientIp) {

    public CreatePaymentCommand toCommand() {
        return new CreatePaymentCommand(orderNo, channelCode, paymentMethod, terminal, openid, clientIp);
    }
}
