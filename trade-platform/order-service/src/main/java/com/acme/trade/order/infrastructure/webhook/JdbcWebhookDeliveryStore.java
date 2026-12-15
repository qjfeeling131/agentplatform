package com.acme.trade.order.infrastructure.webhook;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

/**
 * Webhook 投递记录存储。
 *
 * <p>Outbox 事件先转为投递记录（去重键 event_id + target_url），再由调度器按指数退避投递，
 * 避免一次失败阻塞后续事件。</p>
 */
@Repository
public class JdbcWebhookDeliveryStore {

    private static final String SELECT_NOTIFY_URL = "SELECT notify_url FROM order_trade WHERE order_no = ?";

    private static final String INSERT_DELIVERY = """
            INSERT INTO order_webhook_delivery (event_id, event_type, order_no, target_url, payload,
                status, attempts, next_attempt_at, created_at)
            VALUES (?, ?, ?, ?, ?, 'PENDING', 0, ?, ?)
            """;

    private static final String SELECT_DUE = """
            SELECT id, event_id, event_type, order_no, target_url, payload, attempts
              FROM order_webhook_delivery
             WHERE status = 'PENDING' AND next_attempt_at <= ?
             ORDER BY id
             LIMIT ?
            """;

    private static final String MARK_DELIVERED = """
            UPDATE order_webhook_delivery
               SET status = 'DELIVERED', delivered_at = ?, last_response = ?
             WHERE id = ?
            """;

    private static final String MARK_FAILED = """
            UPDATE order_webhook_delivery
               SET attempts = ?, last_response = ?, next_attempt_at = ?,
                   status = CASE WHEN ? >= ? THEN 'DEAD' ELSE 'PENDING' END
             WHERE id = ?
            """;

    private final JdbcTemplate jdbcTemplate;

    public JdbcWebhookDeliveryStore(JdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = jdbcTemplate;
    }

    public Optional<String> findNotifyUrl(String orderNo) {
        List<String> urls = jdbcTemplate.query(SELECT_NOTIFY_URL,
                (rs, rowNum) -> rs.getString("notify_url"), orderNo);
        return urls.stream()
                .filter(url -> url != null && !url.isBlank())
                .findFirst();
    }

    public void enqueue(String eventId, String eventType, String orderNo, String targetUrl,
                        String payload, Instant now) {
        jdbcTemplate.update(INSERT_DELIVERY,
                eventId, eventType, orderNo, targetUrl, payload,
                TimestampConverter.toTimestamp(now), TimestampConverter.toTimestamp(now));
    }

    public List<WebhookDelivery> fetchDue(Instant now, int limit) {
        return jdbcTemplate.query(SELECT_DUE,
                (rs, rowNum) -> new WebhookDelivery(
                        rs.getLong("id"),
                        rs.getString("event_id"),
                        rs.getString("event_type"),
                        rs.getString("order_no"),
                        rs.getString("target_url"),
                        rs.getString("payload"),
                        rs.getInt("attempts")),
                TimestampConverter.toTimestamp(now), limit);
    }

    public void markDelivered(long id, Instant deliveredAt, String response) {
        jdbcTemplate.update(MARK_DELIVERED,
                TimestampConverter.toTimestamp(deliveredAt), truncate(response), id);
    }

    public void markFailed(long id, int attempts, Instant nextAttemptAt, int maxAttempts, String response) {
        jdbcTemplate.update(MARK_FAILED,
                attempts, truncate(response), TimestampConverter.toTimestamp(nextAttemptAt),
                attempts, maxAttempts, id);
    }

    private String truncate(String value) {
        if (value == null) {
            return null;
        }
        return value.length() <= 500 ? value : value.substring(0, 500);
    }

    /**
     * 待投递记录。
     */
    public record WebhookDelivery(
            long id,
            String eventId,
            String eventType,
            String orderNo,
            String targetUrl,
            String payload,
            int attempts) {
    }
}
