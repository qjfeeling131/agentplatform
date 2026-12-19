package com.acme.trade.app.interfaces.rest.dto;

import java.time.Instant;
import java.util.Map;

/**
 * 统一错误响应体。
 */
public record ApiErrorResponse(String code, String message, String traceId,
                               Instant timestamp, Map<String, Object> details) {
}
