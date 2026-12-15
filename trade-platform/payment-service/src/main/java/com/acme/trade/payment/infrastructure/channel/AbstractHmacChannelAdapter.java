package com.acme.trade.payment.infrastructure.channel;

import com.acme.trade.payment.domain.port.ChannelNotification;
import com.acme.trade.payment.domain.port.ChannelResultStatus;
import com.acme.trade.payment.domain.port.PaymentChannelPort;
import com.acme.trade.shared.error.BusinessException;
import com.acme.trade.shared.error.SystemException;
import com.acme.trade.shared.error.TradeErrorCode;
import com.acme.trade.shared.util.Hashing;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;

import java.time.Instant;
import java.util.Map;

/**
 * 渠道适配器公共基类：统一回调验签与通知解析骨架。
 *
 * <p>生产接入时：微信支付应改为“平台证书 + SHA256withRSA”验签并解密敏感字段，
 * 支付宝应改为 RSA2 验签；这里的 HMAC 实现仅用于闭环联调与安全基线演示。</p>
 */
abstract class AbstractHmacChannelAdapter implements PaymentChannelPort {

    static final String SIGNATURE_HEADER = "X-Channel-Signature";
    static final String CREDENTIAL_SIGN_SECRET = "sign_secret";

    private final ObjectMapper objectMapper;

    protected AbstractHmacChannelAdapter(ObjectMapper objectMapper) {
        this.objectMapper = objectMapper;
    }

    protected ObjectMapper objectMapper() {
        return objectMapper;
    }

    @Override
    public void verifyNotification(String rawBody, Map<String, String> headers, Map<String, String> credentials) {
        String secret = credentials.get(CREDENTIAL_SIGN_SECRET);
        if (secret == null || secret.isBlank()) {
            throw new SystemException(TradeErrorCode.SYSTEM_ERROR,
                    "渠道 " + channelCode() + " 缺少验签密钥配置");
        }
        String signature = headerValue(headers, SIGNATURE_HEADER);
        String expected = Hashing.hmacSha256Hex(secret, rawBody);
        if (!Hashing.constantTimeEquals(expected, signature)) {
            throw new BusinessException(TradeErrorCode.SIGNATURE_INVALID, "渠道回调签名校验失败");
        }
    }

    @Override
    public ChannelNotification parseNotification(String rawBody) {
        try {
            NotificationPayload payload = objectMapper.readValue(rawBody, NotificationPayload.class);
            return new ChannelNotification(
                    payload.notificationId(),
                    payload.merchantId(),
                    payload.paymentNo(),
                    payload.refundNo(),
                    payload.channelTradeNo(),
                    payload.channelRefundNo(),
                    mapStatus(payload.status()),
                    payload.amount(),
                    payload.currency(),
                    payload.occurredAt() == null ? Instant.now() : payload.occurredAt());
        } catch (JsonProcessingException e) {
            throw new BusinessException(TradeErrorCode.CHANNEL_NOTIFICATION_INVALID, "渠道回调报文解析失败");
        }
    }

    protected String toJson(Object payload) {
        try {
            return objectMapper.writeValueAsString(payload);
        } catch (JsonProcessingException e) {
            throw new SystemException(TradeErrorCode.SYSTEM_ERROR, "渠道请求报文序列化失败", e);
        }
    }

    private ChannelResultStatus mapStatus(String status) {
        if (status == null) {
            throw new BusinessException(TradeErrorCode.CHANNEL_NOTIFICATION_INVALID, "渠道回调缺少 status");
        }
        return switch (status.toUpperCase()) {
            case "SUCCESS", "SUCCEEDED", "TRADE_SUCCESS" -> ChannelResultStatus.SUCCESS;
            case "FAILED", "CLOSED", "TRADE_CLOSED" -> ChannelResultStatus.FAILED;
            case "PENDING", "PROCESSING" -> ChannelResultStatus.PENDING;
            default -> ChannelResultStatus.UNKNOWN;
        };
    }

    private String headerValue(Map<String, String> headers, String name) {
        for (Map.Entry<String, String> entry : headers.entrySet()) {
            if (entry.getKey().equalsIgnoreCase(name)) {
                return entry.getValue();
            }
        }
        return null;
    }

    /**
     * 渠道回调标准报文（各渠道适配器在解析阶段统一到该结构）。
     */
    record NotificationPayload(
            String notificationId,
            String merchantId,
            String paymentNo,
            String refundNo,
            String channelTradeNo,
            String channelRefundNo,
            String status,
            long amount,
            String currency,
            Instant occurredAt) {
    }
}
