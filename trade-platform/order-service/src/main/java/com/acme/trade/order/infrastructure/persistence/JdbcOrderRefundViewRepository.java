package com.acme.trade.order.infrastructure.persistence;

import com.acme.trade.order.domain.model.OrderRefundRecord;
import com.acme.trade.order.domain.port.OrderRefundViewRepository;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import java.util.List;

/**
 * 订单侧退款投影表读写（数据来源为支付中心 refund.succeeded 事件）。
 */
@Repository
public class JdbcOrderRefundViewRepository implements OrderRefundViewRepository {

    private static final String UPSERT_UPDATE = """
            UPDATE order_refund_view
               SET refunded_total_amount = ?, status = ?, updated_at = ?
             WHERE refund_no = ?
            """;

    private static final String UPSERT_INSERT = """
            INSERT INTO order_refund_view (refund_no, order_no, payment_no, app_id, tenant_id, currency,
                refund_amount, refunded_total_amount, status, requested_at, updated_at)
            VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
            """;

    private static final String SELECT_BY_ORDER = """
            SELECT refund_no, order_no, payment_no, app_id, tenant_id, currency, refund_amount,
                   refunded_total_amount, status, requested_at, updated_at
              FROM order_refund_view
             WHERE order_no = ? AND app_id = ? AND tenant_id = ?
             ORDER BY id
            """;

    private final JdbcTemplate jdbcTemplate;

    public JdbcOrderRefundViewRepository(JdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = jdbcTemplate;
    }

    @Override
    public void upsert(OrderRefundRecord record) {
        int updated = jdbcTemplate.update(UPSERT_UPDATE,
                record.refundedTotalAmount(),
                record.status(),
                JdbcTimes.toTimestamp(record.updatedAt()),
                record.refundNo());
        if (updated > 0) {
            return;
        }
        try {
            jdbcTemplate.update(UPSERT_INSERT,
                    record.refundNo(),
                    record.orderNo(),
                    record.paymentNo(),
                    record.appId(),
                    record.tenantId(),
                    record.currency(),
                    record.refundAmount(),
                    record.refundedTotalAmount(),
                    record.status(),
                    JdbcTimes.toTimestamp(record.requestedAt()),
                    JdbcTimes.toTimestamp(record.updatedAt()));
        } catch (DuplicateKeyException e) {
            jdbcTemplate.update(UPSERT_UPDATE,
                    record.refundedTotalAmount(),
                    record.status(),
                    JdbcTimes.toTimestamp(record.updatedAt()),
                    record.refundNo());
        }
    }

    @Override
    public List<OrderRefundRecord> findByOrderNo(String appId, String tenantId, String orderNo) {
        return jdbcTemplate.query(SELECT_BY_ORDER,
                (rs, rowNum) -> new OrderRefundRecord(
                        rs.getString("refund_no"),
                        rs.getString("order_no"),
                        rs.getString("payment_no"),
                        rs.getString("app_id"),
                        rs.getString("tenant_id"),
                        rs.getString("currency"),
                        rs.getLong("refund_amount"),
                        rs.getLong("refunded_total_amount"),
                        rs.getString("status"),
                        JdbcTimes.toInstant(rs, "requested_at"),
                        JdbcTimes.toInstant(rs, "updated_at")),
                orderNo, appId, tenantId);
    }
}
