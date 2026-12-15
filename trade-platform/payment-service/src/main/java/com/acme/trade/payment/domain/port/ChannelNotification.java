package com.acme.trade.payment.domain.port;

import java.time.Instant;
import java.util.Objects;

/**
 * 渠道异步通知（已验签后的标准报文）。
 *
 * @param notificationId 渠道通知唯一标识，用于回调幂等
 * @param paymentNo      平台支付单号
 * @param refundNo       平台退款单号，支付通知为 null
 * @param channelTradeNo 渠道支付流水号
 * @param channelRefundNo 渠道退款流水号
 * @param resultStatus   通知结果
 * @param amount         通知金额（最小货币单位）
 */
public record ChannelNotification(
        String notificationId,
        String merchantId,
        String paymentNo,
        String refundNo,
        String channelTradeNo,
        String channelRefundNo,
        ChannelResultStatus resultStatus,
        long amount,
        String currency,
        Instant occurredAt) {

    public ChannelNotification {
        Objects.requireNonNull(notificationId, "notificationId 不能为空");
        Objects.requireNonNull(paymentNo, "paymentNo 不能为空");
        Objects.requireNonNull(resultStatus, "resultStatus 不能为空");
    }

    public boolean isRefundNotification() {
        return refundNo != null && !refundNo.isBlank();
    }
}
