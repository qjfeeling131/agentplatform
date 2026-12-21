package com.acme.trade.app.application;

/**
 * 应用登记服务的业务异常：直接携带对外业务错误码与 HTTP 状态。
 */
public class AppRegistryException extends RuntimeException {

    private final String bizCode;
    private final int httpStatus;

    public AppRegistryException(String bizCode, int httpStatus, String message) {
        super(message);
        this.bizCode = bizCode;
        this.httpStatus = httpStatus;
    }

    public String bizCode() {
        return bizCode;
    }

    public int httpStatus() {
        return httpStatus;
    }
}
