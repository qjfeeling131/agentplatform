package com.acme.trade.order.application.command;

/**
 * 关闭订单用例入参。
 */
public record CloseOrderCommand(String orderNo, String reason) {
}
