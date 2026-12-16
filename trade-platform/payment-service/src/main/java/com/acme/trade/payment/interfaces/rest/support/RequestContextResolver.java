package com.acme.trade.payment.interfaces.rest.support;

import com.acme.trade.shared.context.AppContext;
import com.acme.trade.shared.error.BusinessException;
import com.acme.trade.shared.error.TradeErrorCode;
import com.acme.trade.shared.util.Hashing;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.time.Clock;

/**
 * 校验网关或内部调用方的 HMAC 签名后解析应用上下文，拒绝伪造或重放的租户请求头。
 */
@Component
public class RequestContextResolver {

    public static final String HEADER_APP_ID = "X-App-Id";
    public static final String HEADER_TENANT_ID = "X-Tenant-Id";
    public static final String HEADER_TRACE_ID = "X-Trace-Id";
    public static final String HEADER_CONTEXT_TIMESTAMP = "X-Context-Timestamp";
    public static final String HEADER_CONTEXT_SIGNATURE = "X-Context-Signature";

    private final String sharedSecret;
    private final long toleranceSeconds;
    private final Clock clock;

    public RequestContextResolver(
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

    public AppContext resolve(HttpServletRequest request) {
        String appId = requiredHeader(request, HEADER_APP_ID);
        String tenantId = requiredHeader(request, HEADER_TENANT_ID);
        String traceId = requiredHeader(request, HEADER_TRACE_ID);
        String timestampHeader = request.getHeader(HEADER_CONTEXT_TIMESTAMP);
        String signature = request.getHeader(HEADER_CONTEXT_SIGNATURE);
        if (timestampHeader == null || timestampHeader.isBlank() || signature == null || signature.isBlank()) {
            throw new BusinessException(TradeErrorCode.SIGNATURE_INVALID, "缺少应用上下文签名");
        }
        long timestamp;
        try {
            timestamp = Long.parseLong(timestampHeader);
        } catch (NumberFormatException e) {
            throw new BusinessException(TradeErrorCode.SIGNATURE_INVALID, "应用上下文签名时间戳不合法");
        }
        if (Math.abs(clock.instant().getEpochSecond() - timestamp) > toleranceSeconds) {
            throw new BusinessException(TradeErrorCode.SIGNATURE_INVALID, "应用上下文签名已过期");
        }
        String expected = Hashing.contextSignature(sharedSecret, timestamp, appId, tenantId, traceId);
        if (!Hashing.constantTimeEquals(expected, signature)) {
            throw new BusinessException(TradeErrorCode.SIGNATURE_INVALID, "应用上下文签名校验失败");
        }
        return new AppContext(appId, tenantId, traceId);
    }

    private String requiredHeader(HttpServletRequest request, String name) {
        String value = request.getHeader(name);
        if (value == null || value.isBlank()) {
            throw new BusinessException(TradeErrorCode.APP_CONTEXT_MISSING, "缺少请求头 " + name);
        }
        return value;
    }
}
