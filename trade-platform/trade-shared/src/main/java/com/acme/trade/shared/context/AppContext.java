package com.acme.trade.shared.context;

import java.util.Objects;

/**
 * 应用上下文：由接口层从认证/网关头中解析，显式向下传递。
 *
 * <p>禁止使用静态全局状态（含 ThreadLocal 静态缓存）保存交易上下文，所有用例方法均显式接收该对象。</p>
 */
public record AppContext(String appId, String tenantId, String traceId) {

    public AppContext {
        requireNonBlank(appId, "appId");
        requireNonBlank(tenantId, "tenantId");
        requireNonBlank(traceId, "traceId");
    }

    private static void requireNonBlank(String value, String field) {
        Objects.requireNonNull(value, field + " 不能为空");
        if (value.isBlank()) {
            throw new IllegalArgumentException(field + " 不能为空");
        }
    }
}
