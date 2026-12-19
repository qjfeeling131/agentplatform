package com.acme.trade.app.interfaces.rest.support;

import com.acme.trade.shared.error.BusinessException;
import com.acme.trade.shared.error.TradeErrorCode;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import org.springframework.web.servlet.HandlerExceptionResolver;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;

@Component
public class InternalSecretFilter extends OncePerRequestFilter {

    private static final String PATH_PREFIX = "/internal/v1/apps";

    private final String expectedSecret;
    private final HandlerExceptionResolver exceptionResolver;

    public InternalSecretFilter(
            @Value("${trade.internal.shared-secret}") String expectedSecret,
            @Qualifier("handlerExceptionResolver") HandlerExceptionResolver exceptionResolver) {
        this.expectedSecret = expectedSecret;
        this.exceptionResolver = exceptionResolver;
    }

    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) {
        String path = request.getRequestURI().substring(request.getContextPath().length());
        return !path.equals(PATH_PREFIX) && !path.startsWith(PATH_PREFIX + "/");
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        String providedSecret = request.getHeader("X-Internal-Secret");
        byte[] provided = providedSecret == null
                ? new byte[0] : providedSecret.getBytes(StandardCharsets.UTF_8);
        boolean matches = MessageDigest.isEqual(
                provided, expectedSecret.getBytes(StandardCharsets.UTF_8));
        if (providedSecret == null || expectedSecret.isBlank() || !matches) {
            exceptionResolver.resolveException(request, response, null,
                    new BusinessException(TradeErrorCode.FORBIDDEN, "内部访问密钥缺失或错误"));
            return;
        }
        chain.doFilter(request, response);
    }
}
