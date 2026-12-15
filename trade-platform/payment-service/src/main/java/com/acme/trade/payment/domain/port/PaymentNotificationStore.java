package com.acme.trade.payment.domain.port;

import java.time.Instant;

/**
 * 渠道回调登记端口，用于回调幂等（同一通知只处理一次）。
 */
public interface PaymentNotificationStore {

    /**
     * @return true 表示首次收到该通知
     */
    boolean markReceivedIfAbsent(String channelCode, String notificationId, String rawPayload, Instant receivedAt);
}
