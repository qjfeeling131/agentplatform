package com.acme.trade.payment.domain.port;

/**
 * 渠道支付结果。credentialPayload 为返回给前端的支付凭证（JSON），不含任何密钥。
 */
public record ChannelPayResult(
        ChannelResultStatus status,
        String channelTradeNo,
        String credentialPayload,
        String errorCode,
        String errorMessage) {

    public static ChannelPayResult success(String channelTradeNo, String credentialPayload) {
        return new ChannelPayResult(ChannelResultStatus.SUCCESS, channelTradeNo, credentialPayload, null, null);
    }

    public static ChannelPayResult pending(String channelTradeNo, String credentialPayload) {
        return new ChannelPayResult(ChannelResultStatus.PENDING, channelTradeNo, credentialPayload, null, null);
    }

    public static ChannelPayResult unknown(String errorMessage) {
        return new ChannelPayResult(ChannelResultStatus.UNKNOWN, null, null, "UNKNOWN", errorMessage);
    }

    public static ChannelPayResult failed(String errorCode, String errorMessage) {
        return new ChannelPayResult(ChannelResultStatus.FAILED, null, null, errorCode, errorMessage);
    }
}
