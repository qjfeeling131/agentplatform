package com.acme.trade.order.infrastructure.persistence;

import com.acme.trade.order.domain.model.OrderAmountSnapshot;
import com.acme.trade.order.domain.model.OrderItem;
import com.acme.trade.order.domain.model.OrderStatus;
import com.acme.trade.order.domain.model.OrderStatusEntry;
import com.acme.trade.order.domain.model.TradeOrder;
import com.acme.trade.order.domain.port.OrderRepository;
import com.acme.trade.order.domain.port.OrderRepository.OrderSearchFilter;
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
 * 基于 JdbcTemplate 的订单仓储实现。
 *
 * <p>聚合与明细/快照/状态历史在同一事务内写入；更新使用 version 乐观锁，冲突时抛出系统异常由上层重试。</p>
 */
@Repository
public class JdbcOrderRepository implements OrderRepository {

    private static final String INSERT_ORDER = """
            INSERT INTO order_trade (order_no, app_id, tenant_id, biz_type, biz_order_no, external_user_id,
                currency, total_amount, discount_amount, payable_amount, paid_amount, refunded_amount,
                status, notify_url, expire_at, paid_at, created_at, updated_at, version)
            VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, 0)
            """;

    private static final String UPDATE_ORDER = """
            UPDATE order_trade
               SET status = ?, paid_amount = ?, refunded_amount = ?, paid_at = ?, updated_at = ?,
                   version = version + 1
             WHERE order_no = ? AND version = ?
            """;

    private static final String SELECT_ORDER = """
            SELECT order_no, app_id, tenant_id, biz_type, biz_order_no, external_user_id, currency,
                   total_amount, discount_amount, payable_amount, paid_amount, refunded_amount,
                   status, notify_url, expire_at, paid_at, created_at, updated_at, version
              FROM order_trade
            """;

    private static final String INSERT_ITEM = """
            INSERT INTO order_item (order_no, biz_item_id, name, quantity, unit_amount, total_amount, created_at)
            VALUES (?, ?, ?, ?, ?, ?, ?)
            """;

    private static final String SELECT_ITEMS = """
            SELECT biz_item_id, name, quantity, unit_amount, total_amount
              FROM order_item WHERE order_no = ? ORDER BY id
            """;

    private static final String INSERT_SNAPSHOT = """
            INSERT INTO order_amount_snapshot (order_no, currency, total_amount, discount_amount,
                payable_amount, paid_amount, refunded_amount, snapshot_at)
            VALUES (?, ?, ?, ?, ?, ?, ?, ?)
            """;

    private static final String INSERT_HISTORY = """
            INSERT INTO order_status_history (order_no, from_status, to_status, reason, operator, occurred_at)
            VALUES (?, ?, ?, ?, ?, ?)
            """;

    private final JdbcTemplate jdbcTemplate;

    public JdbcOrderRepository(JdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = jdbcTemplate;
    }

    @Override
    public void insert(TradeOrder order) {
        try {
            jdbcTemplate.update(INSERT_ORDER,
                    order.orderNo(),
                    order.appId(),
                    order.tenantId(),
                    order.bizType(),
                    order.bizOrderNo(),
                    order.externalUserId(),
                    order.amount().currency(),
                    order.amount().totalAmount().amount(),
                    order.amount().discountAmount().amount(),
                    order.amount().payableAmount().amount(),
                    order.amount().paidAmount().amount(),
                    order.amount().refundedAmount().amount(),
                    order.status().name(),
                    order.notifyUrl(),
                    JdbcTimes.toTimestamp(order.expireAt()),
                    JdbcTimes.toTimestamp(order.paidAt()),
                    JdbcTimes.toTimestamp(order.createdAt()),
                    JdbcTimes.toTimestamp(order.updatedAt()));
        } catch (DuplicateKeyException e) {
            throw new DuplicateResourceException("订单已存在: " + order.orderNo(), e);
        }

        for (OrderItem item : order.items()) {
            jdbcTemplate.update(INSERT_ITEM,
                    order.orderNo(),
                    item.bizItemId(),
                    item.name(),
                    item.quantity(),
                    item.unitAmount().amount(),
                    item.totalAmount().amount(),
                    JdbcTimes.toTimestamp(order.createdAt()));
        }

        jdbcTemplate.update(INSERT_SNAPSHOT,
                order.orderNo(),
                order.amount().currency(),
                order.amount().totalAmount().amount(),
                order.amount().discountAmount().amount(),
                order.amount().payableAmount().amount(),
                order.amount().paidAmount().amount(),
                order.amount().refundedAmount().amount(),
                JdbcTimes.toTimestamp(order.createdAt()));

        appendHistory(order);
    }

    @Override
    public void update(TradeOrder order) {
        int affected = jdbcTemplate.update(UPDATE_ORDER,
                order.status().name(),
                order.amount().paidAmount().amount(),
                order.amount().refundedAmount().amount(),
                JdbcTimes.toTimestamp(order.paidAt()),
                JdbcTimes.toTimestamp(order.updatedAt()),
                order.orderNo(),
                order.version());
        if (affected == 0) {
            throw new SystemException(TradeErrorCode.CONCURRENT_MODIFICATION,
                    "订单状态更新冲突，请重试: " + order.orderNo());
        }
        appendHistory(order);
    }

    @Override
    public Optional<TradeOrder> findByOrderNo(String orderNo) {
        List<OrderRow> rows = jdbcTemplate.query(SELECT_ORDER + " WHERE order_no = ?", this::mapRow, orderNo);
        return rows.stream().findFirst().map(this::toAggregate);
    }

    @Override
    public Optional<TradeOrder> findByOrderNo(String appId, String tenantId, String orderNo) {
        List<OrderRow> rows = jdbcTemplate.query(
                SELECT_ORDER + " WHERE order_no = ? AND app_id = ? AND tenant_id = ?",
                this::mapRow, orderNo, appId, tenantId);
        return rows.stream().findFirst().map(this::toAggregate);
    }

    @Override
    public Optional<TradeOrder> findByBizOrderNo(String appId, String tenantId, String bizOrderNo) {
        List<OrderRow> rows = jdbcTemplate.query(
                SELECT_ORDER + " WHERE app_id = ? AND tenant_id = ? AND biz_order_no = ?",
                this::mapRow, appId, tenantId, bizOrderNo);
        return rows.stream().findFirst().map(this::toAggregate);
    }

    @Override
    public List<TradeOrder> findExpired(Instant now, int limit) {
        List<OrderRow> rows = jdbcTemplate.query(
                SELECT_ORDER + " WHERE status = 'CREATED' AND expire_at <= ? ORDER BY expire_at LIMIT ?",
                this::mapRow,
                JdbcTimes.toTimestamp(now), limit);
        return rows.stream().map(this::toAggregate).toList();
    }

    @Override
    public List<TradeOrder> search(OrderSearchFilter filter, int limit, long offset) {
        WhereClause where = buildWhere(filter);
        String sql = SELECT_ORDER + where.sql()
                + " ORDER BY created_at DESC, order_no DESC LIMIT ? OFFSET ?";
        List<Object> args = new java.util.ArrayList<>(where.args());
        args.add(limit);
        args.add(offset);
        List<OrderRow> rows = jdbcTemplate.query(sql, this::mapRow, args.toArray());
        return rows.stream().map(this::toAggregate).toList();
    }

    @Override
    public long countSearch(OrderSearchFilter filter) {
        WhereClause where = buildWhere(filter);
        Long count = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM order_trade" + where.sql(),
                Long.class, where.args().toArray());
        return count == null ? 0L : count;
    }

    /**
     * 构造强制 app_id + tenant_id 隔离的动态查询条件。
     */
    private WhereClause buildWhere(OrderSearchFilter filter) {
        StringBuilder sql = new StringBuilder(" WHERE app_id = ? AND tenant_id = ?");
        List<Object> args = new java.util.ArrayList<>();
        args.add(filter.appId());
        args.add(filter.tenantId());
        if (filter.orderNo() != null && !filter.orderNo().isBlank()) {
            sql.append(" AND LOWER(order_no) LIKE ?");
            args.add("%" + filter.orderNo().trim().toLowerCase() + "%");
        }
        if (filter.bizOrderNo() != null && !filter.bizOrderNo().isBlank()) {
            sql.append(" AND LOWER(biz_order_no) LIKE ?");
            args.add("%" + filter.bizOrderNo().trim().toLowerCase() + "%");
        }
        if (filter.status() != null) {
            sql.append(" AND status = ?");
            args.add(filter.status().name());
        }
        if (filter.externalUserId() != null && !filter.externalUserId().isBlank()) {
            sql.append(" AND external_user_id = ?");
            args.add(filter.externalUserId().trim());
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

    private OrderRow mapRow(ResultSet rs, int rowNum) throws SQLException {
        String currency = rs.getString("currency");
        OrderAmountSnapshot amount = new OrderAmountSnapshot(
                Money.of(rs.getLong("total_amount"), currency),
                Money.of(rs.getLong("discount_amount"), currency),
                Money.of(rs.getLong("payable_amount"), currency),
                Money.of(rs.getLong("paid_amount"), currency),
                Money.of(rs.getLong("refunded_amount"), currency));
        return new OrderRow(
                rs.getString("order_no"),
                rs.getString("app_id"),
                rs.getString("tenant_id"),
                rs.getString("biz_type"),
                rs.getString("biz_order_no"),
                rs.getString("external_user_id"),
                rs.getString("notify_url"),
                amount,
                OrderStatus.valueOf(rs.getString("status")),
                JdbcTimes.toInstant(rs, "paid_at"),
                JdbcTimes.toInstant(rs, "expire_at"),
                JdbcTimes.toInstant(rs, "created_at"),
                JdbcTimes.toInstant(rs, "updated_at"),
                rs.getLong("version"));
    }

    private TradeOrder toAggregate(OrderRow row) {
        List<OrderItem> items = jdbcTemplate.query(SELECT_ITEMS, (rs, rowNum) -> new OrderItem(
                rs.getString("biz_item_id"),
                rs.getString("name"),
                rs.getInt("quantity"),
                Money.of(rs.getLong("unit_amount"), row.amount().currency()),
                Money.of(rs.getLong("total_amount"), row.amount().currency())), row.orderNo());

        return TradeOrder.rehydrate(new TradeOrder.PersistedState(
                row.orderNo(),
                row.appId(),
                row.tenantId(),
                row.bizType(),
                row.bizOrderNo(),
                row.externalUserId(),
                row.notifyUrl(),
                items,
                row.amount(),
                row.status(),
                row.paidAt(),
                row.expireAt(),
                row.createdAt(),
                row.updatedAt(),
                row.version()));
    }

    private void appendHistory(TradeOrder order) {
        for (OrderStatusEntry entry : order.pendingHistory()) {
            jdbcTemplate.update(INSERT_HISTORY,
                    entry.orderNo(),
                    entry.fromStatus(),
                    entry.toStatus(),
                    entry.reason(),
                    entry.operator(),
                    JdbcTimes.toTimestamp(entry.occurredAt()));
        }
        order.clearPendingHistory();
    }

    /**
     * 订单主表行投影，避免在结果集遍历中嵌套查询。
     */
    private record OrderRow(
            String orderNo,
            String appId,
            String tenantId,
            String bizType,
            String bizOrderNo,
            String externalUserId,
            String notifyUrl,
            OrderAmountSnapshot amount,
            OrderStatus status,
            Instant paidAt,
            Instant expireAt,
            Instant createdAt,
            Instant updatedAt,
            long version) {
    }
}
