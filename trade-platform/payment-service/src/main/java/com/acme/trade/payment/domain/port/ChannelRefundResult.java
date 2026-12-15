package com.acme.trade.payment.domain.port;

/**
 * 渠道退款结果。
 */
public record ChannelRefundResult(
        ChannelResultStatus status,
        String channelRefundNo,
        String errorCode,
        String errorMessage) {

    public static ChannelRefundResult success(String channelRefundNo) {
        return new ChannelRefundResult(ChannelResultStatus.SUCCESS, channelRefundNo, null, null);
    }

    public static ChannelRefundResult processing(String channelRefundNo) {
        return new ChannelRefundResult(ChannelResultStatus.PENDING, channelRefundNo, null, null);
    }

    public static ChannelRefundResult unknown(String errorMessage) {
        return new ChannelRefundResult(ChannelResultStatus.UNKNOWN, null, "UNKNOWN", errorMessage);
    }

    public static ChannelRefundResult failed(String errorCode, String errorMessage) {
        return new ChannelRefundResult(ChannelResultStatus.FAILED, null, errorCode, errorMessage);
    }
}
