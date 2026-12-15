package com.acme.trade.payment.interfaces.rest.dto;

import com.acme.trade.payment.application.command.PayCommand;
import jakarta.validation.constraints.Size;

/**
 * 发起支付请求。
 */
public record PayRequest(
        @Size(max = 32) String paymentMethod,
        @Size(max = 32) String terminal,
        @Size(max = 128) String openid,
        @Size(max = 64) String clientIp) {

    public PayCommand toCommand() {
        return new PayCommand(paymentMethod, terminal, openid, clientIp);
    }
}
