package com.acme.trade.payment.interfaces.rest.dto;

import java.time.Instant;
import java.util.Map;

/**
 * 统一错误响应。
 */
public record ApiErrorResponse(
        String code,
        String message,
        String traceId,
        Instant timestamp,
        Map<String, Object> details) {

    public ApiErrorResponse {
        details = details == null ? Map.of() : Map.copyOf(details);
    }
}
