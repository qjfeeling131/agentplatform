package com.acme.trade.payment.application.command;

/**
 * 关闭支付单用例入参。
 */
public record ClosePaymentCommand(String paymentNo, String reason) {
}
