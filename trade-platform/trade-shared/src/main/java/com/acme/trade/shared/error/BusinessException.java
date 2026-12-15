package com.acme.trade.shared.error;

import java.util.Map;

/**
 * 业务异常：可预期的、由请求参数或业务状态导致的失败，返回 4xx。
 */
public class BusinessException extends RuntimeException {

    private final TradeErrorCode errorCode;
    private final Map<String, Object> details;

    public BusinessException(TradeErrorCode errorCode) {
        super(errorCode.message());
        this.errorCode = errorCode;
        this.details = Map.of();
    }

    public BusinessException(TradeErrorCode errorCode, String message) {
        super(message);
        this.errorCode = errorCode;
        this.details = Map.of();
    }

    public BusinessException(TradeErrorCode errorCode, String message, Map<String, Object> details) {
        super(message);
        this.errorCode = errorCode;
        this.details = Map.copyOf(details);
    }

    public TradeErrorCode errorCode() {
        return errorCode;
    }

    public Map<String, Object> details() {
        return details;
    }
}
