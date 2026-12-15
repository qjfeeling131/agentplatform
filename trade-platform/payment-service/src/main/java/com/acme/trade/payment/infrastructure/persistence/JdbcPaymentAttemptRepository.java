package com.acme.trade.payment.infrastructure.persistence;

import com.acme.trade.payment.domain.model.PaymentAttempt;
import com.acme.trade.payment.domain.model.PaymentAttemptStatus;
import com.acme.trade.payment.domain.port.PaymentAttemptRepository;
import com.acme.trade.shared.error.DuplicateResourceException;
import com.acme.trade.shared.error.SystemException;
import com.acme.trade.shared.error.TradeErrorCode;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.util.List;
import java.util.Optional;

/**
 * 支付尝试仓储实现。
 */
@Repository
public class JdbcPaymentAttemptRepository implements PaymentAttemptRepository {

    private static final String INSERT = """
            INSERT INTO payment_attempt (attempt_no, payment_no, channel_code, merchant_id, status,
                channel_trade_no, credential_payload, error_code, error_message, requested_at, finished_at, version)
            VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, 0)
            """;

    private static final String UPDATE = """
            UPDATE payment_attempt
               SET status = ?, channel_trade_no = ?, credential_payload = ?, error_code = ?, error_message = ?,
                   finished_at = ?, version = version + 1
             WHERE attempt_no = ? AND version = ?
            """;

    private static final String SELECT = """
            SELECT attempt_no, payment_no, channel_code, merchant_id, status, channel_trade_no,
                   credential_payload, error_code, error_message, requested_at, finished_at, version
              FROM payment_attempt
            """;

    private final JdbcTemplate jdbcTemplate;

    public JdbcPaymentAttemptRepository(JdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = jdbcTemplate;
    }

    @Override
    public void insert(PaymentAttempt attempt) {
        try {
            jdbcTemplate.update(INSERT,
                    attempt.attemptNo(),
                    attempt.paymentNo(),
                    attempt.channelCode(),
                    attempt.merchantId(),
                    attempt.status().name(),
                    attempt.channelTradeNo(),
                    attempt.credentialPayload(),
                    attempt.errorCode(),
                    attempt.errorMessage(),
                    JdbcTimes.toTimestamp(attempt.requestedAt()),
                    JdbcTimes.toTimestamp(attempt.finishedAt()));
        } catch (DuplicateKeyException e) {
            throw new DuplicateResourceException("支付尝试已存在: " + attempt.attemptNo(), e);
        }
    }

    @Override
    public void update(PaymentAttempt attempt) {
        int affected = jdbcTemplate.update(UPDATE,
                attempt.status().name(),
                attempt.channelTradeNo(),
                attempt.credentialPayload(),
                attempt.errorCode(),
                attempt.errorMessage(),
                JdbcTimes.toTimestamp(attempt.finishedAt()),
                attempt.attemptNo(),
                attempt.version());
        if (affected == 0) {
            throw new SystemException(TradeErrorCode.CONCURRENT_MODIFICATION,
                    "支付尝试更新冲突: " + attempt.attemptNo());
        }
    }

    @Override
    public Optional<PaymentAttempt> findLatestByPaymentNo(String paymentNo) {
        return jdbcTemplate.query(SELECT + " WHERE payment_no = ? ORDER BY id DESC LIMIT 1",
                        this::mapRow, paymentNo)
                .stream().findFirst().map(this::toAggregate);
    }

    @Override
    public List<PaymentAttempt> listByPaymentNo(String paymentNo) {
        return jdbcTemplate.query(SELECT + " WHERE payment_no = ? ORDER BY id", this::mapRow, paymentNo)
                .stream().map(this::toAggregate).toList();
    }

    private Row mapRow(ResultSet rs, int rowNum) throws SQLException {
        return new Row(
                rs.getString("attempt_no"),
                rs.getString("payment_no"),
                rs.getString("channel_code"),
                rs.getString("merchant_id"),
                PaymentAttemptStatus.valueOf(rs.getString("status")),
                rs.getString("channel_trade_no"),
                rs.getString("credential_payload"),
                rs.getString("error_code"),
                rs.getString("error_message"),
                JdbcTimes.toInstant(rs, "requested_at"),
                JdbcTimes.toInstant(rs, "finished_at"),
                rs.getLong("version"));
    }

    private PaymentAttempt toAggregate(Row row) {
        return PaymentAttempt.rehydrate(new PaymentAttempt.PersistedState(
                row.attemptNo(), row.paymentNo(), row.channelCode(), row.merchantId(), row.status(),
                row.channelTradeNo(), row.credentialPayload(), row.errorCode(), row.errorMessage(),
                row.requestedAt(), row.finishedAt(), row.version()));
    }

    private record Row(
            String attemptNo,
            String paymentNo,
            String channelCode,
            String merchantId,
            PaymentAttemptStatus status,
            String channelTradeNo,
            String credentialPayload,
            String errorCode,
            String errorMessage,
            Instant requestedAt,
            Instant finishedAt,
            long version) {
    }
}
