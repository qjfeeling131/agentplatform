package com.acme.trade.payment.application.command;

/**
 * 发起支付用例入参。paymentMethod 为空时沿用支付单上的方式。
 */
public record PayCommand(String paymentMethod, String terminal, String openid, String ipAddress) {
}
