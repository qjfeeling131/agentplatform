package com.acme.trade.event.store;

import com.acme.trade.shared.event.EventEnvelope;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.Optional;

/**
 * Inbox / EventRetry / EventDeadLetter 三表的可移植 JDBC 存储。
 *
 * <p>三张表在 order_center 与 payment_center 的 V2 迁移中同名同构（仅约束名不同），
 * 故共享一份实现。所有 upsert 均采用「先 SELECT 再 INSERT/UPDATE」的标准 SQL，
 * 同时兼容 H2(PostgreSQL 模式) 与 PostgreSQL；调用方须在事务内使用。</p>
 */
public class EventBusJdbcStore {

    private final JdbcTemplate jdbcTemplate;

    public EventBusJdbcStore(JdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = jdbcTemplate;
    }

    // ==================== inbox_event ====================

    /**
     * 消费边界第一步：登记/恢复 PROCESSING。
     *
     * @return true 表示该 (consumer,eventId) 已 PROCESSED，本次为重复投递，调用方应直接 ACK
     */
    public boolean beginOrIsProcessed(String consumerName, EventEnvelope envelope, Instant now) {
        List<String> statuses = jdbcTemplate.queryForList(
                "SELECT status FROM inbox_event WHERE consumer_name = ? AND event_id = ?",
                String.class, consumerName, envelope.eventId());
        if (!statuses.isEmpty()) {
            String status = statuses.get(0);
            if ("PROCESSED".equals(status)) {
                return true;
            }
            jdbcTemplate.update("""
                            UPDATE inbox_event
                               SET status = 'PROCESSING', received_at = ?, error_message = NULL, next_retry_at = NULL
                             WHERE consumer_name = ? AND event_id = ?
                            """,
                    ts(now), consumerName, envelope.eventId());
            return false;
        }
        jdbcTemplate.update("""
                        INSERT INTO inbox_event (consumer_name, event_id, event_type, aggregate_type, aggregate_id,
                            aggregate_version, app_id, tenant_id, status, received_at, retry_count)
                        VALUES (?, ?, ?, ?, ?, ?, ?, ?, 'PROCESSING', ?, 0)
                        """,
                consumerName, envelope.eventId(), envelope.eventType(), envelope.aggregateType(),
                envelope.aggregateId(), envelope.aggregateVersion(), envelope.appId(), envelope.tenantId(), ts(now));
        return false;
    }

    /**
     * 业务处理成功：PROCESSING -&gt; PROCESSED（与业务更新同一事务提交）。
     */
    public void markInboxProcessed(String consumerName, String eventId, Instant now) {
        jdbcTemplate.update("""
                        UPDATE inbox_event
                           SET status = 'PROCESSED', processed_at = ?, error_message = NULL, next_retry_at = NULL
                         WHERE consumer_name = ? AND event_id = ?
                        """,
                ts(now), consumerName, eventId);
    }

    /**
     * 业务处理失败（独立事务）：把 inbox 行置 FAILED 并累加 retry_count。
     * 此前 PROCESSING 行已随业务事务回滚，故此处通常为 INSERT；存在历史 FAILED 行时 UPDATE。
     */
    public void markInboxFailed(String consumerName, EventEnvelope envelope, String error,
                                Instant nextRetryAt, Instant now) {
        Integer exists = jdbcTemplate.queryForObject(
                "SELECT COUNT(1) FROM inbox_event WHERE consumer_name = ? AND event_id = ?",
                Integer.class, consumerName, envelope.eventId());
        String clipped = clip(error, 2000);
        if (exists != null && exists > 0) {
            jdbcTemplate.update("""
                            UPDATE inbox_event
                               SET status = 'FAILED', error_message = ?, retry_count = retry_count + 1,
                                   next_retry_at = ?
                             WHERE consumer_name = ? AND event_id = ?
                            """,
                    clipped, ts(nextRetryAt), consumerName, envelope.eventId());
        } else {
            jdbcTemplate.update("""
                            INSERT INTO inbox_event (consumer_name, event_id, event_type, aggregate_type, aggregate_id,
                                aggregate_version, app_id, tenant_id, status, received_at, error_message,
                                retry_count, next_retry_at)
                            VALUES (?, ?, ?, ?, ?, ?, ?, ?, 'FAILED', ?, ?, 1, ?)
                            """,
                    consumerName, envelope.eventId(), envelope.eventType(), envelope.aggregateType(),
                    envelope.aggregateId(), envelope.aggregateVersion(), envelope.appId(), envelope.tenantId(),
                    ts(now), clipped, ts(nextRetryAt));
        }
    }

    public long countInboxByStatus(String status) {
        Long count = jdbcTemplate.queryForObject(
                "SELECT COUNT(1) FROM inbox_event WHERE status = ?", Long.class, status);
        return count == null ? 0L : count;
    }

    /**
     * 版本顺序闸门（EVT-011）：查询某消费者下指定聚合已 <b>PROCESSED</b> 事件的最大
     * aggregate_version（高水位）。
     *
     * <p>只统计 PROCESSED 行：调用发生在当前事件的 PROCESSING 行 INSERT/UPDATE 之后、
     * 业务 Handler 之前，按状态过滤可避免把当前未完成行（或其它 PROCESSING/FAILED 行）
     * 误算为高水位。无任何 PROCESSED 行时返回 {@code null}（聚合 MAX 无 GROUP BY 时
     * 结果恒为一行 NULL，H2(PG 模式) 与 PostgreSQL 行为一致）。</p>
     */
    public Long findMaxProcessedAggregateVersion(String consumerName, String aggregateId) {
        List<Long> versions = jdbcTemplate.queryForList(
                "SELECT max(aggregate_version) FROM inbox_event "
                        + "WHERE consumer_name = ? AND aggregate_id = ? AND status = 'PROCESSED'",
                Long.class, consumerName, aggregateId);
        return versions.isEmpty() ? null : versions.get(0);
    }

    // ==================== event_retry ====================

    public Optional<Integer> findRetryAttempts(String consumerName, String eventId) {
        List<Integer> attempts = jdbcTemplate.query(
                "SELECT attempts FROM event_retry WHERE consumer_name = ? AND event_id = ?",
                (rs, n) -> rs.getInt(1), consumerName, eventId);
        return attempts.isEmpty() ? Optional.empty() : Optional.of(attempts.get(0));
    }

    /**
     * 写入/更新一次消费失败重试。达到 maxAttempts 时同时落 event_dead_letter。
     *
     * @return true 表示本次失败已达到上限并进入 DLQ
     */
    public boolean recordRetryFailure(String consumerName, EventEnvelope envelope, String envelopePayload,
                                      String exchangeName, String routingKey, String error,
                                      int maxAttempts, Instant nextRetryAt, Instant now) {
        Optional<Integer> prev = findRetryAttempts(consumerName, envelope.eventId());
        int attempts = prev.map(a -> a + 1).orElse(1);
        String clipped = clip(error, 2000);
        if (prev.isPresent()) {
            jdbcTemplate.update("""
                            UPDATE event_retry
                               SET event_type = ?, exchange_name = ?, routing_key = ?, envelope_payload = ?,
                                   attempts = ?, max_attempts = ?, status = 'PENDING', last_error = ?,
                                   next_retry_at = ?, updated_at = ?
                             WHERE consumer_name = ? AND event_id = ?
                            """,
                    envelope.eventType(), exchangeName, routingKey, envelopePayload, attempts, maxAttempts,
                    clipped, ts(nextRetryAt), ts(now), consumerName, envelope.eventId());
        } else {
            jdbcTemplate.update("""
                            INSERT INTO event_retry (consumer_name, event_id, event_type, exchange_name, routing_key,
                                envelope_payload, attempts, max_attempts, status, last_error, next_retry_at,
                                created_at, updated_at)
                            VALUES (?, ?, ?, ?, ?, ?, ?, ?, 'PENDING', ?, ?, ?, ?)
                            """,
                    consumerName, envelope.eventId(), envelope.eventType(), exchangeName, routingKey,
                    envelopePayload, attempts, maxAttempts, clipped, ts(nextRetryAt), ts(now), ts(now));
        }
        if (attempts >= maxAttempts) {
            insertDeadLetter(envelope.eventId(), consumerName, envelope.eventType(), exchangeName, routingKey,
                    envelopePayload, "MAX_RETRY_EXCEEDED: " + clipped, attempts, now);
            jdbcTemplate.update(
                    "UPDATE event_retry SET status = 'DEAD', updated_at = ? WHERE consumer_name = ? AND event_id = ?",
                    ts(now), consumerName, envelope.eventId());
            return true;
        }
        return false;
    }

    public List<RetryRow> findDueRetries(int limit, Instant now) {
        return jdbcTemplate.query("""
                        SELECT id, consumer_name, event_id, event_type, exchange_name, routing_key, envelope_payload,
                               attempts, max_attempts, status, last_error, next_retry_at, created_at, updated_at
                          FROM event_retry
                         WHERE status = 'PENDING' AND next_retry_at <= ?
                         ORDER BY next_retry_at, id
                         LIMIT ?
                        """,
                retryRowMapper(), ts(now), limit);
    }

    public void markRetryDispatched(long id, Instant now) {
        jdbcTemplate.update(
                "UPDATE event_retry SET status = 'DISPATCHED', updated_at = ? WHERE id = ?", ts(now), id);
    }

    public void bumpRetrySchedule(long id, Instant nextRetryAt, String error, Instant now) {
        jdbcTemplate.update("""
                        UPDATE event_retry
                           SET status = 'PENDING', next_retry_at = ?, last_error = ?, updated_at = ?
                         WHERE id = ?
                        """,
                ts(nextRetryAt), clip(error, 2000), ts(now), id);
    }

    public void markRetryProcessed(String consumerName, String eventId, Instant now) {
        jdbcTemplate.update("""
                        UPDATE event_retry SET status = 'PROCESSED', updated_at = ?
                         WHERE consumer_name = ? AND event_id = ? AND status <> 'PROCESSED'
                        """,
                ts(now), consumerName, eventId);
    }

    public long countRetryByStatus(String status) {
        Long count = jdbcTemplate.queryForObject(
                "SELECT COUNT(1) FROM event_retry WHERE status = ?", Long.class, status);
        return count == null ? 0L : count;
    }

    public Optional<RetryRow> findRetryByEventId(String eventId) {
        List<RetryRow> rows = jdbcTemplate.query("""
                        SELECT id, consumer_name, event_id, event_type, exchange_name, routing_key, envelope_payload,
                               attempts, max_attempts, status, last_error, next_retry_at, created_at, updated_at
                          FROM event_retry WHERE event_id = ?
                         ORDER BY id DESC LIMIT 1
                        """,
                retryRowMapper(), eventId);
        return rows.isEmpty() ? Optional.empty() : Optional.of(rows.get(0));
    }

    // ==================== event_dead_letter ====================

    public long insertDeadLetter(String eventId, String consumerName, String eventType,
                                 String exchangeName, String routingKey, String envelopePayload,
                                 String failureReason, int retryCount, Instant now) {
        jdbcTemplate.update("""
                        INSERT INTO event_dead_letter (event_id, consumer_name, event_type, exchange_name, routing_key,
                            envelope_payload, failure_reason, retry_count, status, replay_count, created_at)
                        VALUES (?, ?, ?, ?, ?, ?, ?, ?, 'DEAD', 0, ?)
                        """,
                eventId, consumerName, eventType, exchangeName, routingKey,
                clip(envelopePayload, 16000), clip(failureReason, 2000), retryCount, ts(now));
        Long id = jdbcTemplate.queryForObject(
                "SELECT MAX(id) FROM event_dead_letter WHERE event_id = ?", Long.class, eventId);
        return id == null ? -1L : id;
    }

    public List<DeadLetterRow> listDeadLetters(String status, int limit) {
        if (status == null || status.isBlank()) {
            return jdbcTemplate.query("""
                            SELECT id, event_id, consumer_name, event_type, exchange_name, routing_key, envelope_payload,
                                   failure_reason, retry_count, status, replay_count, replayed_by, created_at, replayed_at
                              FROM event_dead_letter
                             ORDER BY id DESC
                             LIMIT ?
                            """,
                    deadLetterRowMapper(), limit);
        }
        return jdbcTemplate.query("""
                        SELECT id, event_id, consumer_name, event_type, exchange_name, routing_key, envelope_payload,
                               failure_reason, retry_count, status, replay_count, replayed_by, created_at, replayed_at
                          FROM event_dead_letter
                         WHERE status = ?
                         ORDER BY id DESC
                         LIMIT ?
                        """,
                deadLetterRowMapper(), status, limit);
    }

    public Optional<DeadLetterRow> findDeadLetter(long id) {
        List<DeadLetterRow> rows = jdbcTemplate.query("""
                        SELECT id, event_id, consumer_name, event_type, exchange_name, routing_key, envelope_payload,
                               failure_reason, retry_count, status, replay_count, replayed_by, created_at, replayed_at
                          FROM event_dead_letter WHERE id = ?
                        """,
                deadLetterRowMapper(), id);
        return rows.isEmpty() ? Optional.empty() : Optional.of(rows.get(0));
    }

    public void markDeadLetterReplayed(long id, String replayedBy, Instant now) {
        jdbcTemplate.update("""
                        UPDATE event_dead_letter
                           SET status = 'REPLAYED', replay_count = replay_count + 1,
                               replayed_by = ?, replayed_at = ?
                         WHERE id = ?
                        """,
                clip(replayedBy, 128), ts(now), id);
    }

    public long countDeadLetters(String status) {
        Long count = jdbcTemplate.queryForObject(
                "SELECT COUNT(1) FROM event_dead_letter WHERE status = ?", Long.class, status);
        return count == null ? 0L : count;
    }

    public List<DeadLetterRow> findDeadLettersByEventId(String eventId) {
        return jdbcTemplate.query("""
                        SELECT id, event_id, consumer_name, event_type, exchange_name, routing_key, envelope_payload,
                               failure_reason, retry_count, status, replay_count, replayed_by, created_at, replayed_at
                          FROM event_dead_letter WHERE event_id = ?
                         ORDER BY id DESC
                        """,
                deadLetterRowMapper(), eventId);
    }

    // ==================== helpers ====================

    private static Timestamp ts(Instant instant) {
        return instant == null ? null : Timestamp.from(instant);
    }

    private static String clip(String value, int max) {
        if (value == null) {
            return null;
        }
        return value.length() <= max ? value : value.substring(0, max);
    }

    private RowMapper<RetryRow> retryRowMapper() {
        return (rs, n) -> new RetryRow(
                rs.getLong("id"),
                rs.getString("consumer_name"),
                rs.getString("event_id"),
                rs.getString("event_type"),
                rs.getString("exchange_name"),
                rs.getString("routing_key"),
                rs.getString("envelope_payload"),
                rs.getInt("attempts"),
                rs.getInt("max_attempts"),
                rs.getString("status"),
                rs.getString("last_error"),
                instant(rs.getTimestamp("next_retry_at")),
                instant(rs.getTimestamp("created_at")),
                instant(rs.getTimestamp("updated_at")));
    }

    private RowMapper<DeadLetterRow> deadLetterRowMapper() {
        return (rs, n) -> new DeadLetterRow(
                rs.getLong("id"),
                rs.getString("event_id"),
                rs.getString("consumer_name"),
                rs.getString("event_type"),
                rs.getString("exchange_name"),
                rs.getString("routing_key"),
                rs.getString("envelope_payload"),
                rs.getString("failure_reason"),
                rs.getInt("retry_count"),
                rs.getString("status"),
                rs.getInt("replay_count"),
                rs.getString("replayed_by"),
                instant(rs.getTimestamp("created_at")),
                instant(rs.getTimestamp("replayed_at")));
    }

    private static Instant instant(Timestamp timestamp) {
        return timestamp == null ? null : timestamp.toInstant();
    }
}
