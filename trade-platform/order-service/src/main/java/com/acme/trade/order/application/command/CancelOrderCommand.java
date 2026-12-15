package com.acme.trade.order.application.command;

/**
 * 取消订单用例入参。
 */
public record CancelOrderCommand(String orderNo, String reason, String operator) {
}
