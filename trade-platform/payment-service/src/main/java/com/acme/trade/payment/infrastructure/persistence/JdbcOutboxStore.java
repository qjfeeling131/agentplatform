package com.acme.trade.payment.infrastructure.persistence;

import com.acme.trade.shared.outbox.OutboxMessage;
import com.acme.trade.shared.outbox.OutboxStore;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import java.time.Instant;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Optional;

/**
 * 支付 Outbox 存储：与业务数据同事务写入，由 PaymentOutboxRelay 异步投递。
 *
 * <p>V1.1：写入 app/tenant/aggregate_version/exchange/routing 元数据；支持 claim 抢占
 * （状态 PENDING→PROCESSING + locked_by/locked_at 逻辑占位）、同聚合顺序闸门、
 * 僵死锁回收、published_at 与 eventId 查询。抢占采用「先选 Id 再条件 UPDATE」的可移植策略，
 * 同时兼容 H2(PG 模式) 与 PostgreSQL。</p>
 */
@Repository
public class JdbcOutboxStore implements OutboxStore {

    private static final String TABLE = "payment_outbox_event";
    private static final int MAX_ATTEMPTS = 10;

    private static final String INSERT_ONE = """
            INSERT INTO payment_outbox_event (event_id, aggregate_type, aggregate_id, event_type, payload,
                occurred_at, status, attempts, next_attempt_at, created_at,
                app_id, tenant_id, aggregate_version, exchange_name, routing_key)
            VALUES (?, ?, ?, ?, ?, ?, 'PENDING', 0, ?, ?, ?, ?, ?, ?, ?)
            """;

    private static final String SELECT_DISPATCHABLE = """
            SELECT event_id, aggregate_type, aggregate_id, event_type, payload, occurred_at,
                   app_id, tenant_id, aggregate_version, exchange_name, routing_key
              FROM payment_outbox_event
             WHERE status = 'PENDING' AND next_attempt_at <= ?
             ORDER BY id
             LIMIT ?
            """;

    private static final String MARK_DISPATCHED = """
            UPDATE payment_outbox_event
               SET status = 'DISPATCHED', next_attempt_at = ?, published_at = ?,
                   locked_at = NULL, locked_by = NULL
             WHERE event_id = ?
            """;

    private static final String MARK_PUBLISHED = """
            UPDATE payment_outbox_event
               SET status = 'DISPATCHED', published_at = ?,
                   locked_at = NULL, locked_by = NULL
             WHERE event_id = ?
            """;

    private static final String MARK_FAILED = """
            UPDATE payment_outbox_event
               SET attempts = attempts + 1,
                   last_error = ?,
                   next_attempt_at = ?,
                   status = CASE WHEN attempts + 1 >= ? THEN 'DEAD' ELSE 'PENDING' END,
                   locked_at = NULL,
                   locked_by = NULL
             WHERE event_id = ?
            """;

    private static final String SELECT_DEAD = """
            SELECT event_id, aggregate_type, aggregate_id, event_type, payload, occurred_at,
                   app_id, tenant_id, aggregate_version, exchange_name, routing_key
              FROM payment_outbox_event
             WHERE status = 'DEAD'
             ORDER BY id
             LIMIT ?
            """;

    private static final String REQUEUE_DEAD = """
            UPDATE payment_outbox_event
               SET status = 'PENDING', attempts = 0, next_attempt_at = ?, last_error = NULL,
                   locked_at = NULL, locked_by = NULL, published_at = NULL
             WHERE event_id = ? AND status = 'DEAD'
            """;

    private static final String RECLAIM_STALE = """
            UPDATE payment_outbox_event
               SET status = 'PENDING', locked_at = NULL, locked_by = NULL
             WHERE status = 'PROCESSING' AND locked_at < ?
            """;

    private final JdbcTemplate jdbcTemplate;

    public JdbcOutboxStore(JdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = jdbcTemplate;
    }

    @Override
    public void append(OutboxMessage message) {
        long aggregateVersion = message.aggregateVersion() > 0
                ? message.aggregateVersion()
                : nextAggregateVersion(message.aggregateType(), message.aggregateId());
        jdbcTemplate.update(INSERT_ONE,
                message.eventId(),
                message.aggregateType(),
                message.aggregateId(),
                message.eventType(),
                message.payload(),
                JdbcTimes.toTimestamp(message.occurredAt()),
                JdbcTimes.toTimestamp(message.occurredAt()),
                JdbcTimes.toTimestamp(message.occurredAt()),
                message.appId(),
                message.tenantId(),
                aggregateVersion,
                message.exchangeName(),
                message.routingKey());
    }

    /**
     * 同聚合版本号 = 现有 MAX(aggregate_version)+1；历史行默认 0，首个新事件从 1 起。
     */
    private long nextAggregateVersion(String aggregateType, String aggregateId) {
        Long max = jdbcTemplate.queryForObject(
                "SELECT COALESCE(MAX(aggregate_version), 0) FROM payment_outbox_event "
                        + "WHERE aggregate_type = ? AND aggregate_id = ?",
                Long.class, aggregateType, aggregateId);
        return (max == null ? 0L : max) + 1;
    }

    @Override
    public List<OutboxMessage> fetchDispatchable(int limit, Instant now) {
        return jdbcTemplate.query(SELECT_DISPATCHABLE, this::mapRow,
                JdbcTimes.toTimestamp(now), limit);
    }

    @Override
    public void markDispatched(String eventId, Instant dispatchedAt) {
        jdbcTemplate.update(MARK_DISPATCHED,
                JdbcTimes.toTimestamp(dispatchedAt), JdbcTimes.toTimestamp(dispatchedAt), eventId);
    }

    @Override
    public void markPublished(String eventId, Instant publishedAt) {
        int updated = jdbcTemplate.update(MARK_PUBLISHED,
                JdbcTimes.toTimestamp(publishedAt), eventId);
        if (updated == 0) {
            // 兼容仅调用 markDispatched 的旧路径/内存语义
            markDispatched(eventId, publishedAt);
        }
    }

    @Override
    public void markFailed(String eventId, Instant nextAttemptAt, String error) {
        jdbcTemplate.update(MARK_FAILED,
                truncate(error), JdbcTimes.toTimestamp(nextAttemptAt), MAX_ATTEMPTS, eventId);
    }

    @Override
    public List<OutboxMessage> fetchDeadLetters(int limit) {
        return jdbcTemplate.query(SELECT_DEAD, this::mapRow, limit);
    }

    @Override
    public boolean requeueDeadLetter(String eventId, Instant now) {
        return jdbcTemplate.update(REQUEUE_DEAD, JdbcTimes.toTimestamp(now), eventId) == 1;
    }

    @Override
    public int reclaimStaleLocks(String owner, int lockStaleSeconds, Instant now) {
        Instant cutoff = now.minusSeconds(Math.max(1, lockStaleSeconds));
        return jdbcTemplate.update(RECLAIM_STALE, JdbcTimes.toTimestamp(cutoff));
    }

    @Override
    public List<OutboxMessage> claimPending(String owner, int limit, Instant now,
                                           int lockStaleSeconds, boolean orderingGate) {
        int safeLimit = Math.max(1, Math.min(limit, 1000));
        // 1) 僵死 PROCESSING 锁先回收
        reclaimStaleLocks(owner, lockStaleSeconds, now);

        // 2) 选取候选 Id（顺序闸门：同聚合存在更早的未完成版本时跳过本行）
        String gate = orderingGate
                ? " AND NOT EXISTS (SELECT 1 FROM payment_outbox_event earlier "
                + " WHERE earlier.aggregate_type = o.aggregate_type "
                + "   AND earlier.aggregate_id = o.aggregate_id "
                + "   AND earlier.aggregate_version < o.aggregate_version "
                + "   AND earlier.status IN ('PENDING','PROCESSING')) "
                : "";
        List<Long> ids = jdbcTemplate.queryForList("""
                SELECT o.id FROM payment_outbox_event o
                 WHERE o.status = 'PENDING' AND o.next_attempt_at <= ?
                """ + gate + " ORDER BY o.id LIMIT ?",
                Long.class, JdbcTimes.toTimestamp(now), safeLimit);
        if (ids.isEmpty()) {
            return Collections.emptyList();
        }

        // 3) 条件抢占：仅当仍为 PENDING 时置 PROCESSING，防止多实例/并发重复领取
        String placeholders = String.join(",", Collections.nCopies(ids.size(), "?"));
        List<Object> updateArgs = new ArrayList<>();
        updateArgs.add(JdbcTimes.toTimestamp(now));
        updateArgs.add(owner);
        updateArgs.addAll(ids);
        jdbcTemplate.update(
                "UPDATE payment_outbox_event SET status = 'PROCESSING', locked_at = ?, locked_by = ? "
                        + "WHERE status = 'PENDING' AND id IN (" + placeholders + ")",
                updateArgs.toArray());

        // 4) 回读本抢占者持有的行
        List<Object> selectArgs = new ArrayList<>();
        selectArgs.add(owner);
        selectArgs.addAll(ids);
        return jdbcTemplate.query(
                "SELECT event_id, aggregate_type, aggregate_id, event_type, payload, occurred_at, "
                        + "app_id, tenant_id, aggregate_version, exchange_name, routing_key "
                        + "FROM payment_outbox_event WHERE status = 'PROCESSING' AND locked_by = ? "
                        + "AND id IN (" + placeholders + ") ORDER BY id",
                this::mapRow, selectArgs.toArray());
    }

    @Override
    public Optional<OutboxMessage> findByEventId(String eventId) {
        List<OutboxMessage> rows = jdbcTemplate.query(
                "SELECT event_id, aggregate_type, aggregate_id, event_type, payload, occurred_at, "
                        + "app_id, tenant_id, aggregate_version, exchange_name, routing_key "
                        + "FROM payment_outbox_event WHERE event_id = ?",
                this::mapRow, eventId);
        return rows.isEmpty() ? Optional.empty() : Optional.of(rows.get(0));
    }

    private OutboxMessage mapRow(java.sql.ResultSet rs, int rowNum) throws java.sql.SQLException {
        return new OutboxMessage(
                rs.getString("event_id"),
                rs.getString("aggregate_type"),
                rs.getString("aggregate_id"),
                rs.getString("event_type"),
                rs.getString("payload"),
                JdbcTimes.toInstant(rs, "occurred_at"),
                rs.getString("app_id"),
                rs.getString("tenant_id"),
                rs.getLong("aggregate_version"),
                rs.getString("exchange_name"),
                rs.getString("routing_key"));
    }

    private String truncate(String error) {
        if (error == null) {
            return null;
        }
        return error.length() <= 2000 ? error : error.substring(0, 2000);
    }
}
