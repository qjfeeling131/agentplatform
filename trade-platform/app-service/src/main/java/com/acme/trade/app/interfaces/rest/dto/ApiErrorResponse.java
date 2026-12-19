package com.acme.trade.app.interfaces.rest.dto;

import java.time.Instant;
import java.util.Map;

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
