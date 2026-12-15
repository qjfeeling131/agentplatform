package com.acme.trade.shared.idempotency;

import java.util.Optional;

/**
 * 幂等存储端口。
 */
public interface IdempotencyStore {

    Optional<IdempotencyRecord> find(String scope, String appId, String tenantId, String idempotencyKey);

    /**
     * 保存幂等记录。并发重复写由唯一约束保证，冲突时抛出
     * {@link com.acme.trade.shared.error.DuplicateResourceException}。
     */
    void save(IdempotencyRecord record);
}
