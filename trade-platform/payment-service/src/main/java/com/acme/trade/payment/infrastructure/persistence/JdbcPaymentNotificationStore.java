package com.acme.trade.payment.infrastructure.persistence;

import com.acme.trade.payment.domain.port.PaymentNotificationStore;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import java.time.Instant;

/**
 * 渠道回调登记，唯一约束 (channel_code, notification_id) 保证回调幂等。
 */
@Repository
public class JdbcPaymentNotificationStore implements PaymentNotificationStore {

    private static final String INSERT_ONE = """
            INSERT INTO payment_notification (channel_code, notification_id, raw_payload, status, received_at)
            VALUES (?, ?, ?, 'RECEIVED', ?)
            """;

    private final JdbcTemplate jdbcTemplate;

    public JdbcPaymentNotificationStore(JdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = jdbcTemplate;
    }

    @Override
    public boolean markReceivedIfAbsent(String channelCode, String notificationId, String rawPayload,
                                        Instant receivedAt) {
        try {
            jdbcTemplate.update(INSERT_ONE, channelCode, notificationId, rawPayload,
                    JdbcTimes.toTimestamp(receivedAt));
            return true;
        } catch (DuplicateKeyException e) {
            return false;
        }
    }
}
