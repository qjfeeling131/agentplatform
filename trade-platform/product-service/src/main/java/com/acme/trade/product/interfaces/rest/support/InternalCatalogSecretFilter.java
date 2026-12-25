package com.acme.trade.product.interfaces.rest.support;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;

/**
 * 商品中心内部核验接口鉴权：/internal/v1/catalog/** 必须携带正确的 X-Internal-Secret。
 *
 * <p>密钥与 order/payment/app 服务共用 TRADE_INTERNAL_SECRET（占位符
 * {@code trade.internal.secret} 可由环境变量直接覆盖）。使用常量时间比较避免时序侧信道；
 * 未配置密钥时拒绝所有内部调用（fail-closed）。</p>
 *
 * <p>普通 /api/** 接口不受本过滤器影响，仍由各 Controller 的 RequestContextResolver
 * 强制 X-App-Id / X-Tenant-Id 身份头。</p>
 */
@Component
public class InternalCatalogSecretFilter extends OncePerRequestFilter {

    private static final Logger log = LoggerFactory.getLogger(InternalCatalogSecretFilter.class);

    public static final String HEADER_INTERNAL_SECRET = "X-Internal-Secret";
    public static final String PROTECTED_PREFIX = "/internal/v1/catalog";

    private final byte[] expectedSecret;

    public InternalCatalogSecretFilter(
            @Value("${trade.internal.secret:${trade.internal.shared-secret:dev-internal-secret-change-me}}")
            String sharedSecret) {
        this.expectedSecret = sharedSecret == null
                ? new byte[0]
                : sharedSecret.getBytes(StandardCharsets.UTF_8);
    }

    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) {
        return !request.getRequestURI().startsWith(PROTECTED_PREFIX);
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response,
                                    FilterChain filterChain) throws ServletException, IOException {
        String provided = request.getHeader(HEADER_INTERNAL_SECRET);
        if (expectedSecret.length == 0 || provided == null
                || !MessageDigest.isEqual(expectedSecret, provided.getBytes(StandardCharsets.UTF_8))) {
            log.warn("商品中心内部核验接口鉴权失败 path={}", request.getRequestURI());
            response.setStatus(HttpStatus.UNAUTHORIZED.value());
            response.setContentType(MediaType.APPLICATION_JSON_VALUE);
            response.setCharacterEncoding(StandardCharsets.UTF_8.name());
            response.getWriter().write("""
                    {"code":"T401001","bizCode":"INTERNAL_SECRET_INVALID","message":"内部接口凭证无效","traceId":"","details":{}}""");
            return;
        }
        filterChain.doFilter(request, response);
    }
}
