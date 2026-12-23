package com.acme.trade.payment.infrastructure.webhook;

import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * 业务回调地址与投递记录存储。
 *
 * <p>V1.1：每条投递生成并持久化随机 nonce，签名串升级为
 * {@code timestamp.nonce.eventId.payload}；记录最近一次 HTTP response_code；
 * enqueue 对唯一键 (event_id,target_url) 冲突幂等；支持读取每应用 Webhook 密钥密文。</p>
 */
@Repository
public class JdbcPaymentWebhookStore {

    private static final String SELECT_APP_ID_BY_PAYMENT = "SELECT app_id FROM payment_order WHERE payment_no = ?";
    private static final String SELECT_APP_ID_BY_REFUND = "SELECT app_id FROM refund_order WHERE refund_no = ?";

    private static final String SELECT_ENDPOINTS = """
            SELECT url FROM webhook_endpoint WHERE app_id = ? AND enabled = TRUE ORDER BY id
            """;

    private static final String SELECT_ENDPOINT_SECRET = """
            SELECT secret_ciphertext FROM webhook_endpoint WHERE app_id = ? AND url = ? AND enabled = TRUE
            """;

    private static final String INSERT_DELIVERY = """
            INSERT INTO webhook_delivery (event_id, event_type, app_id, target_url, payload, status,
                attempts, next_attempt_at, created_at, nonce)
            VALUES (?, ?, ?, ?, ?, 'PENDING', 0, ?, ?, ?)
            """;

    private static final String SELECT_DUE = """
            SELECT id, event_id, event_type, app_id, target_url, payload, attempts, nonce, response_code
              FROM webhook_delivery
             WHERE status = 'PENDING' AND next_attempt_at <= ?
             ORDER BY id
             LIMIT ?
            """;

    private static final String MARK_DELIVERED = """
            UPDATE webhook_delivery
               SET status = 'DELIVERED', delivered_at = ?, last_response = ?, response_code = ?
             WHERE id = ?
            """;

    private static final String MARK_FAILED = """
            UPDATE webhook_delivery
               SET attempts = ?, last_response = ?, response_code = ?, next_attempt_at = ?,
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

    /**
     * 读取端点级 Webhook 密钥密文（AES-GCM）；未配置时返回 null，由分发器回退全局密钥。
     */
    public String findEndpointSecretCiphertext(String appId, String targetUrl) {
        List<String> values = jdbcTemplate.query(SELECT_ENDPOINT_SECRET,
                (rs, rowNum) -> rs.getString("secret_ciphertext"), appId, targetUrl);
        return values.stream().filter(s -> s != null && !s.isBlank()).findFirst().orElse(null);
    }

    /**
     * 幂等入队：同一 (event_id,target_url) 已存在时静默忽略（Outbox 至少一次重投安全）。
     *
     * @return true 表示新插入；false 表示命中唯一键已存在
     */
    public boolean enqueue(String eventId, String eventType, String appId, String targetUrl,
                           String payload, Instant now) {
        String nonce = UUID.randomUUID().toString().replace("-", "");
        try {
            jdbcTemplate.update(INSERT_DELIVERY, eventId, eventType, appId, targetUrl, payload,
                    Timestamp.from(now), Timestamp.from(now), nonce);
            return true;
        } catch (DuplicateKeyException duplicate) {
            return false;
        }
    }

    public List<Delivery> fetchDue(Instant now, int limit) {
        return jdbcTemplate.query(SELECT_DUE,
                (rs, rowNum) -> new Delivery(
                        rs.getLong("id"),
                        rs.getString("event_id"),
                        rs.getString("event_type"),
                        rs.getString("app_id"),
                        rs.getString("target_url"),
                        rs.getString("payload"),
                        rs.getInt("attempts"),
                        rs.getString("nonce"),
                        (Integer) rs.getObject("response_code")),
                Timestamp.from(now), limit);
    }

    public void markDelivered(long id, Instant deliveredAt, String response, int responseCode) {
        jdbcTemplate.update(MARK_DELIVERED, Timestamp.from(deliveredAt), truncate(response), responseCode, id);
    }

    public void markFailed(long id, int attempts, Instant nextAttemptAt, int maxAttempts,
                           String response, Integer responseCode) {
        jdbcTemplate.update(MARK_FAILED, attempts, truncate(response), responseCode,
                Timestamp.from(nextAttemptAt), attempts, maxAttempts, id);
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
    public record Delivery(long id, String eventId, String eventType, String appId, String targetUrl,
                           String payload, int attempts, String nonce, Integer responseCode) {
    }
}
