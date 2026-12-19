package com.acme.trade.payment.domain.port;

/**
 * 渠道账单中的成功交易流水，金额统一为分。
 */
public record ChannelBillEntry(String paymentNo, String channelTradeNo, long amountFen) {
}
