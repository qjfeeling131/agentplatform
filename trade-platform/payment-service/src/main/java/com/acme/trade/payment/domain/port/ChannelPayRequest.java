package com.acme.trade.payment.domain.port;

import com.acme.trade.payment.domain.model.ClientContext;

/**
 * 发起渠道支付的请求参数。
 */
public record ChannelPayRequest(
        String paymentNo,
        String attemptNo,
        String orderNo,
        String merchantId,
        String channelCode,
        String paymentMethod,
        String currency,
        long amount,
        ClientContext clientContext) {
}
