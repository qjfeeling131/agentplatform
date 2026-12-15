package com.acme.trade.shared.error;

/**
 * 唯一约束冲突异常：由基础设施层把数据库唯一键冲突翻译为该异常，应用层据此做幂等重放。
 */
public class DuplicateResourceException extends RuntimeException {

    public DuplicateResourceException(String message) {
        super(message);
    }

    public DuplicateResourceException(String message, Throwable cause) {
        super(message, cause);
    }
}
