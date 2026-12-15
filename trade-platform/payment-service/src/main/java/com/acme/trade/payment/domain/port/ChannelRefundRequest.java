package com.acme.trade.payment.domain.port;

/**
 * 发起渠道退款的请求参数。
 */
public record ChannelRefundRequest(
        String refundNo,
        String paymentNo,
        String channelTradeNo,
        String merchantId,
        String channelCode,
        String currency,
        long amount,
        String reason) {
}
