package com.acme.trade.product.infrastructure.persistence;

import com.acme.trade.shared.outbox.OutboxMessage;
import com.acme.trade.shared.outbox.OutboxStore;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import java.time.Instant;
import java.util.List;

/**
 * 商品中心 Outbox 存储：与业务数据同事务写入，由 ProductOutboxRelay 异步轮询标记。
 * 表结构与 order_outbox_event 对齐。
 */
@Repository
public class JdbcProductOutboxStore implements OutboxStore {

    private static final String INSERT_ONE = """
            INSERT INTO product_outbox_event (event_id, aggregate_type, aggregate_id, event_type, payload,
                occurred_at, status, attempts, next_attempt_at, created_at)
            VALUES (?, ?, ?, ?, ?, ?, 'PENDING', 0, ?, ?)
            """;

    private static final String SELECT_DISPATCHABLE = """
            SELECT event_id, aggregate_type, aggregate_id, event_type, payload, occurred_at
              FROM product_outbox_event
             WHERE status = 'PENDING' AND next_attempt_at <= ?
             ORDER BY id
             LIMIT ?
            """;

    private static final String MARK_DISPATCHED = """
            UPDATE product_outbox_event SET status = 'DISPATCHED', next_attempt_at = ? WHERE event_id = ?
            """;

    private static final String MARK_FAILED = """
            UPDATE product_outbox_event
               SET attempts = attempts + 1,
                   last_error = ?,
                   next_attempt_at = ?,
                   status = CASE WHEN attempts + 1 >= ? THEN 'DEAD' ELSE 'PENDING' END
             WHERE event_id = ?
            """;

    private static final int MAX_ATTEMPTS = 10;

    private static final String SELECT_DEAD = """
            SELECT event_id, aggregate_type, aggregate_id, event_type, payload, occurred_at
              FROM product_outbox_event
             WHERE status = 'DEAD'
             ORDER BY id
             LIMIT ?
            """;

    private static final String REQUEUE_DEAD = """
            UPDATE product_outbox_event
               SET status = 'PENDING', attempts = 0, next_attempt_at = ?, last_error = NULL
             WHERE event_id = ? AND status = 'DEAD'
            """;

    private final JdbcTemplate jdbcTemplate;

    public JdbcProductOutboxStore(JdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = jdbcTemplate;
    }

    @Override
    public void append(OutboxMessage message) {
        jdbcTemplate.update(INSERT_ONE,
                message.eventId(),
                message.aggregateType(),
                message.aggregateId(),
                message.eventType(),
                message.payload(),
                JdbcTimes.toTimestamp(message.occurredAt()),
                JdbcTimes.toTimestamp(message.occurredAt()),
                JdbcTimes.toTimestamp(message.occurredAt()));
    }

    @Override
    public List<OutboxMessage> fetchDispatchable(int limit, Instant now) {
        return jdbcTemplate.query(SELECT_DISPATCHABLE,
                (rs, rowNum) -> new OutboxMessage(
                        rs.getString("event_id"),
                        rs.getString("aggregate_type"),
                        rs.getString("aggregate_id"),
                        rs.getString("event_type"),
                        rs.getString("payload"),
                        JdbcTimes.toInstant(rs, "occurred_at")),
                JdbcTimes.toTimestamp(now), limit);
    }

    @Override
    public void markDispatched(String eventId, Instant dispatchedAt) {
        jdbcTemplate.update(MARK_DISPATCHED, JdbcTimes.toTimestamp(dispatchedAt), eventId);
    }

    @Override
    public void markFailed(String eventId, Instant nextAttemptAt, String error) {
        jdbcTemplate.update(MARK_FAILED,
                truncate(error), JdbcTimes.toTimestamp(nextAttemptAt), MAX_ATTEMPTS, eventId);
    }

    @Override
    public List<OutboxMessage> fetchDeadLetters(int limit) {
        return jdbcTemplate.query(SELECT_DEAD,
                (rs, rowNum) -> new OutboxMessage(
                        rs.getString("event_id"),
                        rs.getString("aggregate_type"),
                        rs.getString("aggregate_id"),
                        rs.getString("event_type"),
                        rs.getString("payload"),
                        JdbcTimes.toInstant(rs, "occurred_at")),
                limit);
    }

    @Override
    public boolean requeueDeadLetter(String eventId, Instant now) {
        return jdbcTemplate.update(REQUEUE_DEAD, JdbcTimes.toTimestamp(now), eventId) == 1;
    }

    private String truncate(String error) {
        if (error == null) {
            return null;
        }
        return error.length() <= 500 ? error : error.substring(0, 500);
    }
}
