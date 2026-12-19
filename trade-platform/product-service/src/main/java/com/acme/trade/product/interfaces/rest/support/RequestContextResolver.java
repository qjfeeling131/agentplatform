package com.acme.trade.product.interfaces.rest.support;

import com.acme.trade.shared.context.AppContext;
import com.acme.trade.shared.error.BusinessException;
import com.acme.trade.shared.error.TradeErrorCode;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.stereotype.Component;

import java.util.UUID;

/**
 * 从认证上下文请求头解析应用上下文。
 *
 * <p>appId / tenantId 只能来自网关注入的请求头，绝不接受请求体传入，防止越权指定其他租户。</p>
 */
@Component
public class RequestContextResolver {

    public static final String HEADER_APP_ID = "X-App-Id";
    public static final String HEADER_TENANT_ID = "X-Tenant-Id";
    public static final String HEADER_USER_ID = "X-User-Id";
    public static final String HEADER_TRACE_ID = "X-Trace-Id";

    public AppContext resolve(HttpServletRequest request) {
        String appId = request.getHeader(HEADER_APP_ID);
        if (appId == null || appId.isBlank()) {
            throw new BusinessException(TradeErrorCode.APP_CONTEXT_MISSING, "缺少请求头 " + HEADER_APP_ID);
        }
        String tenantId = request.getHeader(HEADER_TENANT_ID);
        if (tenantId == null || tenantId.isBlank()) {
            throw new BusinessException(TradeErrorCode.APP_CONTEXT_MISSING, "缺少请求头 " + HEADER_TENANT_ID);
        }
        String traceId = request.getHeader(HEADER_TRACE_ID);
        if (traceId == null || traceId.isBlank()) {
            traceId = UUID.randomUUID().toString().replace("-", "");
        }
        return new AppContext(appId, tenantId, traceId);
    }

    /**
     * 操作人：优先使用网关注入的 X-User-Id，缺失时回落 app:{appId}。
     */
    public String resolveOperator(HttpServletRequest request, AppContext context) {
        String userId = request.getHeader(HEADER_USER_ID);
        if (userId != null && !userId.isBlank()) {
            return userId;
        }
        return "app:" + context.appId();
    }
}
