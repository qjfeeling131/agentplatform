package com.acme.trade.order.infrastructure.persistence;

import com.acme.trade.order.domain.port.OrderCompensationRepository;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

/**
 * order_trade 补偿列的 JDBC 适配器。只更新补偿字段，不触碰订单主状态与 version，
 * 因而不会与订单乐观锁更新相互覆盖。
 */
@Repository
public class JdbcOrderCompensationRepository implements OrderCompensationRepository {

    private static final String MARK_REQUESTED = """
            UPDATE order_trade
               SET compensation_status = 'REQUESTED', updated_at = ?
             WHERE order_no = ? AND compensation_status = 'NONE'
            """;

    private static final String MARK_REFUNDED = """
            UPDATE order_trade
               SET compensation_status = 'REFUNDED', compensation_refund_no = ?, updated_at = ?
             WHERE order_no = ?
            """;

    private static final String MARK_FAILED = """
            UPDATE order_trade
               SET compensation_status = 'FAILED', updated_at = ?
             WHERE order_no = ? AND compensation_status <> 'REFUNDED'
            """;

    private static final String SELECT_STATE = """
            SELECT order_no, compensation_status, compensation_refund_no
              FROM order_trade WHERE order_no = ?
            """;

    private final JdbcTemplate jdbcTemplate;

    public JdbcOrderCompensationRepository(JdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = jdbcTemplate;
    }

    @Override
    public void markRequested(String orderNo, Instant now) {
        jdbcTemplate.update(MARK_REQUESTED, JdbcTimes.toTimestamp(now), orderNo);
    }

    @Override
    public void markRefunded(String orderNo, String refundNo, Instant now) {
        jdbcTemplate.update(MARK_REFUNDED, refundNo, JdbcTimes.toTimestamp(now), orderNo);
    }

    @Override
    public void markFailed(String orderNo, String reason, Instant now) {
        jdbcTemplate.update(MARK_FAILED, JdbcTimes.toTimestamp(now), orderNo);
    }

    @Override
    public Optional<CompensationState> findByOrderNo(String orderNo) {
        List<CompensationState> rows = jdbcTemplate.query(SELECT_STATE,
                (rs, n) -> new CompensationState(
                        rs.getString("order_no"),
                        rs.getString("compensation_status"),
                        rs.getString("compensation_refund_no")),
                orderNo);
        return rows.isEmpty() ? Optional.empty() : Optional.of(rows.get(0));
    }
}
