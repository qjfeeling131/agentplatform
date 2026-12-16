package com.acme.trade.order.interfaces.rest.support;

import com.acme.trade.shared.context.AppContext;
import com.acme.trade.shared.error.BusinessException;
import com.acme.trade.shared.error.TradeErrorCode;
import com.acme.trade.shared.util.Hashing;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.time.Instant;
import java.util.UUID;

/**
 * 从网关认证请求头解析应用上下文。
 *
 * <p>appId / tenantId 只能来自网关注入的请求头，且必须携带网关或受信内部服务的
 * HMAC 签名；即使调用方伪造 X-App-Id / X-Tenant-Id，没有签名也无法通过。</p>
 */
@Component
public class RequestContextResolver {

    public static final String HEADER_APP_ID = "X-App-Id";
    public static final String HEADER_TENANT_ID = "X-Tenant-Id";
    public static final String HEADER_TRACE_ID = "X-Trace-Id";
    public static final String HEADER_TIMESTAMP = "X-Eap-Timestamp";
    public static final String HEADER_SIGNATURE = "X-Eap-Signature";

    private final String sharedSecret;
    private final long toleranceSeconds;

    public RequestContextResolver(
            @Value("${trade.gateway.shared-secret}") String sharedSecret,
            @Value("${trade.gateway.signature-tolerance-seconds:300}") long toleranceSeconds) {
        this.sharedSecret = sharedSecret;
        this.toleranceSeconds = toleranceSeconds;
    }

    public AppContext resolve(HttpServletRequest request) {
        String appId = request.getHeader(HEADER_APP_ID);
        if (appId == null || appId.isBlank()) {
            throw new BusinessException(TradeErrorCode.APP_CONTEXT_MISSING, "缺少请求头 " + HEADER_APP_ID);
        }
        String tenantId = request.getHeader(HEADER_TENANT_ID);
        if (tenantId == null || tenantId.isBlank()) {
            throw new BusinessException(TradeErrorCode.APP_CONTEXT_MISSING, "缺少请求头 " + HEADER_TENANT_ID);
        }
        verifySignature(request, appId, tenantId);
        String traceId = request.getHeader(HEADER_TRACE_ID);
        if (traceId == null || traceId.isBlank()) {
            traceId = UUID.randomUUID().toString().replace("-", "");
        }
        return new AppContext(appId, tenantId, traceId);
    }

    private void verifySignature(HttpServletRequest request, String appId, String tenantId) {
        String timestamp = request.getHeader(HEADER_TIMESTAMP);
        String signature = request.getHeader(HEADER_SIGNATURE);
        if (timestamp == null || timestamp.isBlank() || signature == null || signature.isBlank()) {
            throw new BusinessException(TradeErrorCode.SIGNATURE_INVALID, "缺少内部请求签名");
        }
        long issuedAt;
        try {
            issuedAt = Long.parseLong(timestamp);
        } catch (NumberFormatException e) {
            throw new BusinessException(TradeErrorCode.SIGNATURE_INVALID, "内部请求时间戳无效");
        }
        if (Math.abs(Instant.now().getEpochSecond() - issuedAt) > toleranceSeconds) {
            throw new BusinessException(TradeErrorCode.SIGNATURE_INVALID, "内部请求签名已过期");
        }
        String payload = timestamp + "." + request.getMethod() + "." + request.getRequestURI()
                + "." + appId + "." + tenantId;
        String expected = Hashing.hmacSha256Hex(sharedSecret, payload);
        if (!Hashing.constantTimeEquals(expected, signature)) {
            throw new BusinessException(TradeErrorCode.SIGNATURE_INVALID, "内部请求签名无效");
        }
    }
}
