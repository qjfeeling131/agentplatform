package com.acme.trade.order.infrastructure.webhook;

import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * Webhook 投递记录存储。
 *
 * <p>Outbox 事件先转为投递记录（去重键 event_id + target_url），再由调度器按指数退避投递，
 * 避免一次失败阻塞后续事件。</p>
 *
 * <p>V1.1：每条投递生成并持久化随机 nonce，签名串升级为
 * {@code timestamp.nonce.eventId.payload}；记录最近一次 HTTP response_code；
 * enqueue 对唯一键冲突幂等（Outbox 重投不会产生重复投递行）。</p>
 */
@Repository
public class JdbcWebhookDeliveryStore {

    private static final String SELECT_NOTIFY_URL = "SELECT notify_url FROM order_trade WHERE order_no = ?";

    private static final String INSERT_DELIVERY = """
            INSERT INTO order_webhook_delivery (event_id, event_type, order_no, target_url, payload,
                status, attempts, next_attempt_at, created_at, nonce)
            VALUES (?, ?, ?, ?, ?, 'PENDING', 0, ?, ?, ?)
            """;

    private static final String SELECT_DUE = """
            SELECT id, event_id, event_type, order_no, target_url, payload, attempts, nonce, response_code
              FROM order_webhook_delivery
             WHERE status = 'PENDING' AND next_attempt_at <= ?
             ORDER BY id
             LIMIT ?
            """;

    private static final String MARK_DELIVERED = """
            UPDATE order_webhook_delivery
               SET status = 'DELIVERED', delivered_at = ?, last_response = ?, response_code = ?
             WHERE id = ?
            """;

    private static final String MARK_FAILED = """
            UPDATE order_webhook_delivery
               SET attempts = ?, last_response = ?, response_code = ?, next_attempt_at = ?,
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

    /**
     * 幂等入队：同一 (event_id,target_url) 已存在时静默忽略（Outbox 至少一次重投安全）。
     *
     * @return true 表示新插入；false 表示命中唯一键已存在
     */
    public boolean enqueue(String eventId, String eventType, String orderNo, String targetUrl,
                           String payload, Instant now) {
        String nonce = UUID.randomUUID().toString().replace("-", "");
        try {
            jdbcTemplate.update(INSERT_DELIVERY,
                    eventId, eventType, orderNo, targetUrl, payload,
                    TimestampConverter.toTimestamp(now), TimestampConverter.toTimestamp(now), nonce);
            return true;
        } catch (DuplicateKeyException duplicate) {
            return false;
        }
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
                        rs.getInt("attempts"),
                        rs.getString("nonce"),
                        (Integer) rs.getObject("response_code")),
                TimestampConverter.toTimestamp(now), limit);
    }

    public void markDelivered(long id, Instant deliveredAt, String response, int responseCode) {
        jdbcTemplate.update(MARK_DELIVERED,
                TimestampConverter.toTimestamp(deliveredAt), truncate(response),
                responseCode, id);
    }

    public void markFailed(long id, int attempts, Instant nextAttemptAt, int maxAttempts,
                           String response, Integer responseCode) {
        jdbcTemplate.update(MARK_FAILED,
                attempts, truncate(response), responseCode, TimestampConverter.toTimestamp(nextAttemptAt),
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
            int attempts,
            String nonce,
            Integer responseCode) {
    }
}
