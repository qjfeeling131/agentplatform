package com.acme.trade.product.infrastructure.persistence;

import com.acme.trade.shared.error.DuplicateResourceException;
import com.acme.trade.shared.idempotency.IdempotencyRecord;
import com.acme.trade.shared.idempotency.IdempotencyStore;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;

/**
 * 商品中心幂等存储：唯一约束 (scope, app_id, tenant_id, idempotency_key) 保证并发下的幂等语义。
 * 表结构与 order_idempotency 对齐。
 */
@Repository
public class JdbcProductIdempotencyStore implements IdempotencyStore {

    private static final String SELECT_ONE = """
            SELECT scope, app_id, tenant_id, idempotency_key, request_hash, resource_no, created_at
              FROM product_idempotency
             WHERE scope = ? AND app_id = ? AND tenant_id = ? AND idempotency_key = ?
            """;

    private static final String INSERT_ONE = """
            INSERT INTO product_idempotency (scope, app_id, tenant_id, idempotency_key, request_hash, resource_no, created_at)
            VALUES (?, ?, ?, ?, ?, ?, ?)
            """;

    private final JdbcTemplate jdbcTemplate;

    public JdbcProductIdempotencyStore(JdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = jdbcTemplate;
    }

    @Override
    public Optional<IdempotencyRecord> find(String scope, String appId, String tenantId, String idempotencyKey) {
        List<IdempotencyRecord> records = jdbcTemplate.query(SELECT_ONE,
                (rs, rowNum) -> new IdempotencyRecord(
                        rs.getString("scope"),
                        rs.getString("app_id"),
                        rs.getString("tenant_id"),
                        rs.getString("idempotency_key"),
                        rs.getString("request_hash"),
                        rs.getString("resource_no"),
                        JdbcTimes.toInstant(rs, "created_at")),
                scope, appId, tenantId, idempotencyKey);
        return records.stream().findFirst();
    }

    @Override
    public void save(IdempotencyRecord record) {
        try {
            jdbcTemplate.update(INSERT_ONE,
                    record.scope(),
                    record.appId(),
                    record.tenantId(),
                    record.idempotencyKey(),
                    record.requestHash(),
                    record.resourceNo(),
                    JdbcTimes.toTimestamp(record.createdAt()));
        } catch (DuplicateKeyException e) {
            throw new DuplicateResourceException("幂等键冲突: " + record.idempotencyKey(), e);
        }
    }
}
