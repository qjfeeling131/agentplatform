package com.acme.trade.payment.infrastructure.webhook;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;

/**
 * 业务回调地址与投递记录存储。
 */
@Repository
public class JdbcPaymentWebhookStore {

    private static final String SELECT_APP_ID_BY_PAYMENT = "SELECT app_id FROM payment_order WHERE payment_no = ?";
    private static final String SELECT_APP_ID_BY_REFUND = "SELECT app_id FROM refund_order WHERE refund_no = ?";

    private static final String SELECT_ENDPOINTS = """
            SELECT url FROM webhook_endpoint WHERE app_id = ? AND enabled = TRUE ORDER BY id
            """;

    private static final String INSERT_DELIVERY = """
            INSERT INTO webhook_delivery (event_id, event_type, app_id, target_url, payload, status,
                attempts, next_attempt_at, created_at)
            VALUES (?, ?, ?, ?, ?, 'PENDING', 0, ?, ?)
            """;

    private static final String SELECT_DUE = """
            SELECT id, event_id, event_type, target_url, payload, attempts
              FROM webhook_delivery
             WHERE status = 'PENDING' AND next_attempt_at <= ?
             ORDER BY id
             LIMIT ?
            """;

    private static final String MARK_DELIVERED = """
            UPDATE webhook_delivery SET status = 'DELIVERED', delivered_at = ?, last_response = ? WHERE id = ?
            """;

    private static final String MARK_FAILED = """
            UPDATE webhook_delivery
               SET attempts = ?, last_response = ?, next_attempt_at = ?,
                   status = CASE WHEN ? >= ? THEN 'DEAD' ELSE 'PENDING' END
             WHERE id = ?
            """;

    private final JdbcTemplate jdbcTemplate;

    public JdbcPaymentWebhookStore(JdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = jdbcTemplate;
    }

    public String findAppId(String aggregateType, String aggregateId) {
        String sql = "PAYMENT".equals(aggregateType) ? SELECT_APP_ID_BY_PAYMENT : SELECT_APP_ID_BY_REFUND;
        List<String> values = jdbcTemplate.query(sql, (rs, rowNum) -> rs.getString("app_id"), aggregateId);
        return values.stream().findFirst().orElse(null);
    }

    public List<String> findEndpointUrls(String appId) {
        return jdbcTemplate.query(SELECT_ENDPOINTS, (rs, rowNum) -> rs.getString("url"), appId);
    }

    public void enqueue(String eventId, String eventType, String appId, String targetUrl,
                        String payload, Instant now) {
        jdbcTemplate.update(INSERT_DELIVERY, eventId, eventType, appId, targetUrl, payload,
                Timestamp.from(now), Timestamp.from(now));
    }

    public List<Delivery> fetchDue(Instant now, int limit) {
        return jdbcTemplate.query(SELECT_DUE,
                (rs, rowNum) -> new Delivery(
                        rs.getLong("id"),
                        rs.getString("event_id"),
                        rs.getString("event_type"),
                        rs.getString("target_url"),
                        rs.getString("payload"),
                        rs.getInt("attempts")),
                Timestamp.from(now), limit);
    }

    public void markDelivered(long id, Instant deliveredAt, String response) {
        jdbcTemplate.update(MARK_DELIVERED, Timestamp.from(deliveredAt), truncate(response), id);
    }

    public void markFailed(long id, int attempts, Instant nextAttemptAt, int maxAttempts, String response) {
        jdbcTemplate.update(MARK_FAILED, attempts, truncate(response), Timestamp.from(nextAttemptAt),
                attempts, maxAttempts, id);
    }

    private String truncate(String value) {
        if (value == null) {
            return null;
        }
        return value.length() <= 500 ? value : value.substring(0, 500);
    }

    public record Delivery(long id, String eventId, String eventType, String targetUrl,
                           String payload, int attempts) {
    }
}
