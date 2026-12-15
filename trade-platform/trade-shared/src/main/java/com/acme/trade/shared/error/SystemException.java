package com.acme.trade.shared.error;

/**
 * 系统异常：依赖故障、数据不一致、编程错误等，需要告警与人工介入，返回 5xx。
 */
public class SystemException extends RuntimeException {

    private final TradeErrorCode errorCode;

    public SystemException(TradeErrorCode errorCode, String message) {
        super(message);
        this.errorCode = errorCode;
    }

    public SystemException(TradeErrorCode errorCode, String message, Throwable cause) {
        super(message, cause);
        this.errorCode = errorCode;
    }

    public TradeErrorCode errorCode() {
        return errorCode;
    }
}
