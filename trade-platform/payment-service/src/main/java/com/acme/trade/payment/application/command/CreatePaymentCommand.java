package com.acme.trade.payment.application.command;

/**
 * 创建支付单用例入参。金额不在入参中，必须由服务端向订单中心核验。
 */
public record CreatePaymentCommand(
        String orderNo,
        String channelCode,
        String paymentMethod,
        String terminal,
        String openid,
        String ipAddress) {
}
