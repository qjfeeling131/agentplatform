package com.acme.trade.payment.application.command;

/**
 * 创建退款单用例入参。币种继承支付单，不接受调用方指定。
 */
public record CreateRefundCommand(String paymentNo, long refundAmount, String reason) {
}
