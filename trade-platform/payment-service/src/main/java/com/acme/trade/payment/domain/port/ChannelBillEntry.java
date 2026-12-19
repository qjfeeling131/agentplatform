package com.acme.trade.payment.domain.port;

/**
 * 渠道账单中的一笔成功交易（已归一化为平台字段）。
 *
 * @param paymentNo      平台支付单号（渠道账单中的商户订单号）
 * @param channelTradeNo 渠道交易号
 * @param amountFen      渠道记账金额，单位分
 */
public record ChannelBillEntry(String paymentNo, String channelTradeNo, long amountFen) {
}
