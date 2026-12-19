package com.acme.trade.product.interfaces.rest.dto;

import java.time.Instant;
import java.util.Map;

/**
 * 统一错误响应。
 *
 * @param code    TradeErrorCode 的数字码（如 T404401）
 * @param bizCode 业务错误枚举名（如 PRODUCT_NOT_FOUND），便于调用方按名称处理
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
