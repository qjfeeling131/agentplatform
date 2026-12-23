package com.acme.trade.payment.infrastructure.persistence;

import com.acme.trade.payment.domain.model.ClientContext;
import com.acme.trade.payment.domain.model.PaymentOrder;
import com.acme.trade.payment.domain.model.PaymentStatus;
import com.acme.trade.payment.domain.model.PaymentStatusEntry;
import com.acme.trade.payment.domain.port.PaymentOrderRepository;
import com.acme.trade.payment.domain.port.PaymentOrderRepository.PaymentSearchFilter;
import com.acme.trade.shared.error.DuplicateResourceException;
import com.acme.trade.shared.error.SystemException;
import com.acme.trade.shared.error.TradeErrorCode;
import com.acme.trade.shared.money.Money;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.Optional;

/**
 * 支付单仓储实现（JdbcTemplate + 乐观锁）。
 */
@Repository
public class JdbcPaymentOrderRepository implements PaymentOrderRepository {

    private static final String INSERT = """
            INSERT INTO payment_order (payment_no, order_no, app_id, tenant_id, merchant_id, channel_code,
                payment_method, currency, amount, refunded_amount, status, client_terminal, client_openid, client_ip,
                paid_at, fail_reason, created_at, updated_at, version)
            VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, 0)
            """;

    private static final String UPDATE = """
            UPDATE payment_order
               SET status = ?, refunded_amount = ?, paid_at = ?, fail_reason = ?, updated_at = ?,
                   version = version + 1
             WHERE payment_no = ? AND version = ?
            """;

    private static final String SELECT = """
            SELECT payment_no, order_no, app_id, tenant_id, merchant_id, channel_code, payment_method,
                   currency, amount, refunded_amount, status, client_terminal, client_openid, client_ip,
                   paid_at, fail_reason, created_at, updated_at, version
              FROM payment_order
            """;

    private static final String INSERT_HISTORY = """
            INSERT INTO payment_status_history (payment_no, from_status, to_status, reason, operator, occurred_at)
            VALUES (?, ?, ?, ?, ?, ?)
            """;

    private final JdbcTemplate jdbcTemplate;

    public JdbcPaymentOrderRepository(JdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = jdbcTemplate;
    }

    @Override
    public void insert(PaymentOrder order) {
        try {
            jdbcTemplate.update(INSERT,
                    order.paymentNo(),
                    order.orderNo(),
                    order.appId(),
                    order.tenantId(),
                    order.merchantId(),
                    order.channelCode(),
                    order.paymentMethod(),
                    order.amount().currency(),
                    order.amount().amount(),
                    order.refundedAmount().amount(),
                    order.status().name(),
                    order.clientContext().terminal(),
                    order.clientContext().openid(),
                    order.clientContext().ipAddress(),
                    JdbcTimes.toTimestamp(order.paidAt()),
                    order.failReason(),
                    JdbcTimes.toTimestamp(order.createdAt()),
                    JdbcTimes.toTimestamp(order.updatedAt()));
        } catch (DuplicateKeyException e) {
            throw new DuplicateResourceException("支付单已存在: " + order.paymentNo(), e);
        }
        appendHistory(order);
    }

    @Override
    public void update(PaymentOrder order) {
        int affected = jdbcTemplate.update(UPDATE,
                order.status().name(),
                order.refundedAmount().amount(),
                JdbcTimes.toTimestamp(order.paidAt()),
                order.failReason(),
                JdbcTimes.toTimestamp(order.updatedAt()),
                order.paymentNo(),
                order.version());
        if (affected == 0) {
            throw new SystemException(TradeErrorCode.CONCURRENT_MODIFICATION,
                    "支付单更新冲突，请重试: " + order.paymentNo());
        }
        appendHistory(order);
    }

    @Override
    public Optional<PaymentOrder> findByPaymentNo(String paymentNo) {
        return jdbcTemplate.query(SELECT + " WHERE payment_no = ?", this::mapRow, paymentNo)
                .stream().findFirst().map(this::toAggregate);
    }

    @Override
    public Optional<PaymentOrder> findByPaymentNo(String appId, String tenantId, String paymentNo) {
        return jdbcTemplate.query(SELECT + " WHERE payment_no = ? AND app_id = ? AND tenant_id = ?",
                        this::mapRow, paymentNo, appId, tenantId)
                .stream().findFirst().map(this::toAggregate);
    }

    @Override
    public Optional<PaymentOrder> lockByPaymentNo(String appId, String tenantId, String paymentNo) {
        return jdbcTemplate.query(SELECT + " WHERE payment_no = ? AND app_id = ? AND tenant_id = ? FOR UPDATE",
                        this::mapRow, paymentNo, appId, tenantId)
                .stream().findFirst().map(this::toAggregate);
    }

    @Override
    public List<PaymentOrder> findActiveByOrderNo(String appId, String tenantId, String orderNo) {
        return jdbcTemplate.query(SELECT + """
                         WHERE order_no = ? AND app_id = ? AND tenant_id = ? AND status <> 'CLOSED'
                         ORDER BY id DESC
                        """,
                        this::mapRow, orderNo, appId, tenantId)
                .stream().map(this::toAggregate).toList();
    }

    @Override
    public List<PaymentOrder> listSucceededBetween(String appId, String tenantId, Instant from,
                                                   Instant to, String channelCode) {
        return jdbcTemplate.query(SELECT + """
                         WHERE app_id = ? AND tenant_id = ? AND status = 'SUCCEEDED'
                           AND channel_code = ? AND paid_at >= ? AND paid_at < ?
                         ORDER BY id
                        """,
                        this::mapRow, appId, tenantId, channelCode,
                        JdbcTimes.toTimestamp(from), JdbcTimes.toTimestamp(to))
                .stream().map(this::toAggregate).toList();
    }

    @Override
    public List<PaymentOrder> listStuckBefore(Instant updatedBefore, int limit) {
        return jdbcTemplate.query(SELECT + """
                         WHERE status IN ('PAYING', 'UNKNOWN') AND updated_at < ?
                         ORDER BY updated_at, id
                         LIMIT ?
                        """,
                        this::mapRow, JdbcTimes.toTimestamp(updatedBefore), limit)
                .stream().map(this::toAggregate).toList();
    }

    @Override
    public List<PaymentOrder> listUnresolvedBetween(String appId, String tenantId, Instant from,
                                                    Instant to, String channelCode) {
        return jdbcTemplate.query(SELECT + """
                         WHERE app_id = ? AND tenant_id = ? AND channel_code = ?
                           AND status NOT IN ('SUCCEEDED', 'CLOSED')
                           AND created_at >= ? AND created_at < ?
                         ORDER BY id
                        """,
                        this::mapRow, appId, tenantId, channelCode,
                        JdbcTimes.toTimestamp(from), JdbcTimes.toTimestamp(to))
                .stream().map(this::toAggregate).toList();
    }

    @Override
    public List<PaymentOrder> search(PaymentSearchFilter filter, int limit, long offset) {
        WhereClause where = buildWhere(filter);
        String sql = SELECT + where.sql()
                + " ORDER BY created_at DESC, payment_no DESC LIMIT ? OFFSET ?";
        List<Object> args = new java.util.ArrayList<>(where.args());
        args.add(limit);
        args.add(offset);
        return jdbcTemplate.query(sql, this::mapRow, args.toArray())
                .stream().map(this::toAggregate).toList();
    }

    @Override
    public long countSearch(PaymentSearchFilter filter) {
        WhereClause where = buildWhere(filter);
        Long count = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM payment_order" + where.sql(),
                Long.class, where.args().toArray());
        return count == null ? 0L : count;
    }

    /**
     * 构造强制 app_id + tenant_id 隔离的动态查询条件。
     */
    private WhereClause buildWhere(PaymentSearchFilter filter) {
        StringBuilder sql = new StringBuilder(" WHERE app_id = ? AND tenant_id = ?");
        List<Object> args = new java.util.ArrayList<>();
        args.add(filter.appId());
        args.add(filter.tenantId());
        if (filter.paymentNo() != null && !filter.paymentNo().isBlank()) {
            sql.append(" AND LOWER(payment_no) LIKE ?");
            args.add("%" + filter.paymentNo().trim().toLowerCase() + "%");
        }
        if (filter.orderNo() != null && !filter.orderNo().isBlank()) {
            sql.append(" AND LOWER(order_no) LIKE ?");
            args.add("%" + filter.orderNo().trim().toLowerCase() + "%");
        }
        if (filter.channelCode() != null && !filter.channelCode().isBlank()) {
            sql.append(" AND channel_code = ?");
            args.add(filter.channelCode().trim());
        }
        if (filter.status() != null) {
            sql.append(" AND status = ?");
            args.add(filter.status().name());
        }
        if (filter.from() != null) {
            sql.append(" AND created_at >= ?");
            args.add(JdbcTimes.toTimestamp(filter.from()));
        }
        if (filter.to() != null) {
            sql.append(" AND created_at < ?");
            args.add(JdbcTimes.toTimestamp(filter.to()));
        }
        return new WhereClause(sql.toString(), args);
    }

    private record WhereClause(String sql, List<Object> args) {
    }

    private Row mapRow(ResultSet rs, int rowNum) throws SQLException {
        return new Row(
                rs.getString("payment_no"),
                rs.getString("order_no"),
                rs.getString("app_id"),
                rs.getString("tenant_id"),
                rs.getString("merchant_id"),
                rs.getString("channel_code"),
                rs.getString("payment_method"),
                Money.of(rs.getLong("amount"), rs.getString("currency")),
                Money.of(rs.getLong("refunded_amount"), rs.getString("currency")),
                PaymentStatus.valueOf(rs.getString("status")),
                new ClientContext(rs.getString("client_terminal"), rs.getString("client_openid"), rs.getString("client_ip")),
                JdbcTimes.toInstant(rs, "paid_at"),
                rs.getString("fail_reason"),
                JdbcTimes.toInstant(rs, "created_at"),
                JdbcTimes.toInstant(rs, "updated_at"),
                rs.getLong("version"));
    }

    private PaymentOrder toAggregate(Row row) {
        return PaymentOrder.rehydrate(new PaymentOrder.PersistedState(
                row.paymentNo(), row.orderNo(), row.appId(), row.tenantId(), row.merchantId(),
                row.channelCode(), row.paymentMethod(), row.amount(), row.clientContext(), row.status(),
                row.refundedAmount(), row.paidAt(), row.failReason(), row.createdAt(), row.updatedAt(), row.version()));
    }

    @Override
    public int incrementRecoveryAttempts(String paymentNo, Instant now) {
        jdbcTemplate.update("""
                UPDATE payment_order
                   SET recovery_attempts = recovery_attempts + 1,
                       last_recovery_at = ?
                 WHERE payment_no = ?
                """, Timestamp.from(now), paymentNo);
        Integer attempts = jdbcTemplate.queryForObject(
                "SELECT recovery_attempts FROM payment_order WHERE payment_no = ?",
                Integer.class, paymentNo);
        return attempts == null ? 0 : attempts;
    }

    @Override
    public List<RecoverySnapshot> listRecoverySnapshots(int limit) {
        int normalized = Math.max(1, Math.min(limit, 500));
        return jdbcTemplate.query("""
                SELECT payment_no, order_no, app_id, tenant_id, status,
                       recovery_attempts, last_recovery_at, updated_at
                  FROM payment_order
                 WHERE status IN ('PAYING', 'UNKNOWN')
                 ORDER BY updated_at ASC
                 LIMIT ?
                """, (rs, rowNum) -> new RecoverySnapshot(
                        rs.getString("payment_no"),
                        rs.getString("order_no"),
                        rs.getString("app_id"),
                        rs.getString("tenant_id"),
                        rs.getString("status"),
                        rs.getInt("recovery_attempts"),
                        JdbcTimes.toInstant(rs, "last_recovery_at"),
                        JdbcTimes.toInstant(rs, "updated_at")),
                normalized);
    }

    private void appendHistory(PaymentOrder order) {
        for (PaymentStatusEntry entry : order.pendingHistory()) {
            jdbcTemplate.update(INSERT_HISTORY,
                    entry.paymentNo(), entry.fromStatus(), entry.toStatus(), entry.reason(), entry.operator(),
                    JdbcTimes.toTimestamp(entry.occurredAt()));
        }
        order.clearPendingHistory();
    }

    private record Row(
            String paymentNo,
            String orderNo,
            String appId,
            String tenantId,
            String merchantId,
            String channelCode,
            String paymentMethod,
            Money amount,
            Money refundedAmount,
            PaymentStatus status,
            ClientContext clientContext,
            Instant paidAt,
            String failReason,
            Instant createdAt,
            Instant updatedAt,
            long version) {
    }
}
