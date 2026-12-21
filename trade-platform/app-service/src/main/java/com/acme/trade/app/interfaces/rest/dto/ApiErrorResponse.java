package com.acme.trade.app.interfaces.rest.dto;

import java.time.Instant;
import java.util.Map;

/**
 * 统一错误响应：同时给出平台错误码与业务错误码，便于网关和调用方分别处理。
 */
public record ApiErrorResponse(
        String code,
        String bizCode,
        String message,
        String traceId,
        Instant timestamp,
        Map<String, Object> details) {

    public ApiErrorResponse {
        details = details == null ? Map.of() : Map.copyOf(details);
    }
}
