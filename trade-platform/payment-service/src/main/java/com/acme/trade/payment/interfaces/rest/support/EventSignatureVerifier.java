package com.acme.trade.payment.interfaces.rest.support;

import com.acme.trade.shared.error.BusinessException;
import com.acme.trade.shared.error.TradeErrorCode;
import com.acme.trade.shared.util.Hashing;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.time.Clock;

/**
 * 内部事件签名校验：HMAC-SHA256(secret, timestamp.eventId.body)。
 *
 * <p>同时校验时间戳窗口，避免重放攻击。与订单中心同名组件保持完全一致的算法与配置键，
 * 便于两个服务共享同一内部密钥。</p>
 */
@Component
public class EventSignatureVerifier {

    private final String sharedSecret;
    private final long toleranceSeconds;
    private final Clock clock;

    public EventSignatureVerifier(
            @Value("${trade.internal.shared-secret}") String sharedSecret,
            @Value("${trade.internal.signature-tolerance-seconds:300}") long toleranceSeconds,
            Clock clock) {
        if (sharedSecret == null || sharedSecret.isBlank()) {
            throw new IllegalStateException("trade.internal.shared-secret 不能为空");
        }
        this.sharedSecret = sharedSecret;
        this.toleranceSeconds = toleranceSeconds;
        this.clock = clock;
    }

    public void verify(long timestampSeconds, String eventId, String rawBody, String signature) {
        long now = clock.instant().getEpochSecond();
        if (Math.abs(now - timestampSeconds) > toleranceSeconds) {
            throw new BusinessException(TradeErrorCode.SIGNATURE_INVALID, "事件时间戳超出允许窗口");
        }
        String expected = Hashing.hmacSha256Hex(sharedSecret,
                timestampSeconds + "." + eventId + "." + rawBody);
        if (!Hashing.constantTimeEquals(expected, signature)) {
            throw new BusinessException(TradeErrorCode.SIGNATURE_INVALID, "事件签名校验失败");
        }
    }
}
