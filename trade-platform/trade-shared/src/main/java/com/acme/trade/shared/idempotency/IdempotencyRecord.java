package com.acme.trade.shared.idempotency;

import java.time.Instant;

/**
 * 幂等记录：同一 (scope, appId, tenantId, idempotencyKey) 只允许绑定一个业务资源。
 *
 * @param scope          用例作用域，如 ORDER_CREATE / PAYMENT_CREATE / REFUND_CREATE
 * @param appId          接入应用
 * @param tenantId       租户
 * @param idempotencyKey 调用方传入的幂等键
 * @param requestHash    请求体摘要，用于识别“同键不同请求”的误用
 * @param resourceNo     首次请求创建的业务单号
 * @param createdAt      首次请求时间
 */
public record IdempotencyRecord(
        String scope,
        String appId,
        String tenantId,
        String idempotencyKey,
        String requestHash,
        String resourceNo,
        Instant createdAt) {
}
