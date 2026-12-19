package com.acme.trade.app.domain.model;

import java.time.Instant;

/**
 * 应用与租户的绑定关系；只有 ACTIVE 绑定允许在交易接口中携带对应租户上下文。
 */
public record AppTenantBinding(String appId, String tenantId, String status,
                               Instant createdAt, Instant updatedAt) {
}
