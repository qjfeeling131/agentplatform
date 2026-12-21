package com.acme.trade.app.interfaces.rest.support;

import com.acme.trade.app.application.AppRegistryException;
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
 * 内部接口鉴权：/internal/v1/apps/** 必须携带正确的 X-Internal-Secret。
 *
 * <p>使用定长比较避免时序侧信道；未配置密钥时拒绝所有内部调用（fail closed）。</p>
 */
@Component
public class InternalSecretFilter extends OncePerRequestFilter {

    private static final Logger log = LoggerFactory.getLogger(InternalSecretFilter.class);
    private static final String HEADER = "X-Internal-Secret";
    private static final String PROTECTED_PREFIX = "/internal/v1/apps";

    private final byte[] expectedSecret;

    public InternalSecretFilter(@Value("${trade.internal.shared-secret:}") String sharedSecret) {
        this.expectedSecret = sharedSecret == null ? new byte[0] : sharedSecret.getBytes(StandardCharsets.UTF_8);
    }

    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) {
        return !request.getRequestURI().startsWith(PROTECTED_PREFIX);
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response,
                                    FilterChain filterChain) throws ServletException, IOException {
        String provided = request.getHeader(HEADER);
        if (expectedSecret.length == 0 || provided == null
                || !MessageDigest.isEqual(expectedSecret, provided.getBytes(StandardCharsets.UTF_8))) {
            log.warn("内部接口鉴权失败 path={}", request.getRequestURI());
            response.setStatus(HttpStatus.UNAUTHORIZED.value());
            response.setContentType(MediaType.APPLICATION_JSON_VALUE);
            response.setCharacterEncoding(StandardCharsets.UTF_8.name());
            response.getWriter().write("""
                    {"code":"APP_INTERNAL_UNAUTHORIZED","bizCode":"APP_INTERNAL_UNAUTHORIZED","message":"内部接口凭证无效","traceId":"","details":{}}""");
            return;
        }
        filterChain.doFilter(request, response);
    }
}
