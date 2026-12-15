package com.acme.trade.payment.infrastructure.persistence;

import com.acme.trade.payment.domain.model.RefundOrder;
import com.acme.trade.payment.domain.model.RefundStatus;
import com.acme.trade.payment.domain.model.RefundStatusEntry;
import com.acme.trade.payment.domain.port.RefundOrderRepository;
import com.acme.trade.shared.error.DuplicateResourceException;
import com.acme.trade.shared.error.SystemException;
import com.acme.trade.shared.error.TradeErrorCode;
import com.acme.trade.shared.money.Money;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.util.List;
import java.util.Optional;

/**
 * 退款单仓储实现。
 */
@Repository
public class JdbcRefundOrderRepository implements RefundOrderRepository {

    private static final String INSERT = """
            INSERT INTO refund_order (refund_no, payment_no, order_no, app_id, tenant_id, merchant_id,
                channel_code, currency, refund_amount, status, reason, channel_refund_no, fail_reason,
                requested_at, finished_at, created_at, updated_at, version)
            VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, NULL, NULL, ?, NULL, ?, ?, 0)
            """;

    private static final String UPDATE = """
            UPDATE refund_order
               SET status = ?, channel_refund_no = ?, fail_reason = ?, finished_at = ?, updated_at = ?,
                   version = version + 1
             WHERE refund_no = ? AND version = ?
            """;

    private static final String SELECT = """
            SELECT refund_no, payment_no, order_no, app_id, tenant_id, merchant_id, channel_code, currency,
                   refund_amount, status, reason, channel_refund_no, fail_reason, requested_at, finished_at,
                   created_at, updated_at, version
              FROM refund_order
            """;

    private static final String INSERT_HISTORY = """
            INSERT INTO refund_status_history (refund_no, from_status, to_status, reason, operator, occurred_at)
            VALUES (?, ?, ?, ?, ?, ?)
            """;

    private final JdbcTemplate jdbcTemplate;

    public JdbcRefundOrderRepository(JdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = jdbcTemplate;
    }

    @Override
    public void insert(RefundOrder refund) {
        try {
            jdbcTemplate.update(INSERT,
                    refund.refundNo(),
                    refund.paymentNo(),
                    refund.orderNo(),
                    refund.appId(),
                    refund.tenantId(),
                    refund.merchantId(),
                    refund.channelCode(),
                    refund.refundAmount().currency(),
                    refund.refundAmount().amount(),
                    refund.status().name(),
                    refund.reason(),
                    JdbcTimes.toTimestamp(refund.requestedAt()),
                    JdbcTimes.toTimestamp(refund.requestedAt()),
                    JdbcTimes.toTimestamp(refund.requestedAt()));
        } catch (DuplicateKeyException e) {
            throw new DuplicateResourceException("退款单已存在: " + refund.refundNo(), e);
        }
        appendHistory(refund);
    }

    @Override
    public void update(RefundOrder refund) {
        int affected = jdbcTemplate.update(UPDATE,
                refund.status().name(),
                refund.channelRefundNo(),
                refund.failReason(),
                JdbcTimes.toTimestamp(refund.finishedAt()),
                JdbcTimes.toTimestamp(refund.updatedAt()),
                refund.refundNo(),
                refund.version());
        if (affected == 0) {
            throw new SystemException(TradeErrorCode.CONCURRENT_MODIFICATION,
                    "退款单更新冲突，请重试: " + refund.refundNo());
        }
        appendHistory(refund);
    }

    @Override
    public Optional<RefundOrder> findByRefundNo(String refundNo) {
        return jdbcTemplate.query(SELECT + " WHERE refund_no = ?", this::mapRow, refundNo)
                .stream().findFirst().map(this::toAggregate);
    }

    @Override
    public Optional<RefundOrder> findByRefundNo(String appId, String tenantId, String refundNo) {
        return jdbcTemplate.query(SELECT + " WHERE refund_no = ? AND app_id = ? AND tenant_id = ?",
                        this::mapRow, refundNo, appId, tenantId)
                .stream().findFirst().map(this::toAggregate);
    }

    @Override
    public List<RefundOrder> listByPaymentNo(String paymentNo) {
        return jdbcTemplate.query(SELECT + " WHERE payment_no = ? ORDER BY id", this::mapRow, paymentNo)
                .stream().map(this::toAggregate).toList();
    }

    private Row mapRow(ResultSet rs, int rowNum) throws SQLException {
        return new Row(
                rs.getString("refund_no"),
                rs.getString("payment_no"),
                rs.getString("order_no"),
                rs.getString("app_id"),
                rs.getString("tenant_id"),
                rs.getString("merchant_id"),
                rs.getString("channel_code"),
                Money.of(rs.getLong("refund_amount"), rs.getString("currency")),
                rs.getString("reason"),
                RefundStatus.valueOf(rs.getString("status")),
                rs.getString("channel_refund_no"),
                rs.getString("fail_reason"),
                JdbcTimes.toInstant(rs, "requested_at"),
                JdbcTimes.toInstant(rs, "finished_at"),
                JdbcTimes.toInstant(rs, "updated_at"),
                rs.getLong("version"));
    }

    private RefundOrder toAggregate(Row row) {
        return RefundOrder.rehydrate(new RefundOrder.PersistedState(
                row.refundNo(), row.paymentNo(), row.orderNo(), row.appId(), row.tenantId(), row.merchantId(),
                row.channelCode(), row.refundAmount(), row.reason(), row.status(), row.channelRefundNo(),
                row.failReason(), row.requestedAt(), row.finishedAt(), row.updatedAt(), row.version()));
    }

    private void appendHistory(RefundOrder refund) {
        for (RefundStatusEntry entry : refund.pendingHistory()) {
            jdbcTemplate.update(INSERT_HISTORY,
                    entry.refundNo(), entry.fromStatus(), entry.toStatus(), entry.reason(), entry.operator(),
                    JdbcTimes.toTimestamp(entry.occurredAt()));
        }
        refund.clearPendingHistory();
    }

    private record Row(
            String refundNo,
            String paymentNo,
            String orderNo,
            String appId,
            String tenantId,
            String merchantId,
            String channelCode,
            Money refundAmount,
            String reason,
            RefundStatus status,
            String channelRefundNo,
            String failReason,
            Instant requestedAt,
            Instant finishedAt,
            Instant updatedAt,
            long version) {
    }
}
