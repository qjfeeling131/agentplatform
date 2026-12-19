package com.acme.trade.payment.infrastructure.persistence;

import com.acme.trade.payment.domain.port.ReconciliationRepository;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/**
 * 对账批次与明细存储。
 */
@Repository
public class JdbcReconciliationRepository implements ReconciliationRepository {

    private static final String INSERT_BATCH = """
            INSERT INTO payment_reconciliation_batch (batch_no, app_id, tenant_id, biz_date, channel_code,
                total_count, matched_count, mismatched_count, status, created_at)
            VALUES (?, ?, ?, ?, ?, 0, 0, 0, 'RUNNING', ?)
            """;

    private static final String FINISH_BATCH = """
            UPDATE payment_reconciliation_batch
               SET total_count = ?, matched_count = ?, mismatched_count = ?, status = 'FINISHED', finished_at = ?
             WHERE batch_no = ?
            """;

    private static final String INSERT_DETAIL = """
            INSERT INTO payment_reconciliation_detail (batch_no, payment_no, local_amount, channel_amount,
                diff_type, remark, created_at)
            VALUES (?, ?, ?, ?, ?, ?, ?)
            """;

    private static final String SELECT_BATCH = """
            SELECT batch_no, app_id, tenant_id, biz_date, channel_code, total_count, matched_count,
                   mismatched_count, status, created_at, finished_at
              FROM payment_reconciliation_batch
            """;

    private final JdbcTemplate jdbcTemplate;

    public JdbcReconciliationRepository(JdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = jdbcTemplate;
    }

    @Override
    public void insertBatch(String batchNo, String appId, String tenantId, String bizDate,
                            String channelCode, Instant createdAt) {
        jdbcTemplate.update(INSERT_BATCH, batchNo, appId, tenantId, bizDate, channelCode,
                JdbcTimes.toTimestamp(createdAt));
    }

    @Override
    public void finishBatch(String batchNo, int totalCount, int matchedCount, int mismatchedCount,
                            Instant finishedAt) {
        jdbcTemplate.update(FINISH_BATCH, totalCount, matchedCount, mismatchedCount,
                JdbcTimes.toTimestamp(finishedAt), batchNo);
    }

    @Override
    public void insertDetail(String batchNo, String paymentNo, long localAmount, long channelAmount,
                             String status, String remark) {
        jdbcTemplate.update(INSERT_DETAIL, batchNo, paymentNo, localAmount, channelAmount,
                status, remark, JdbcTimes.toTimestamp(Instant.now()));
    }

    @Override
    public List<BatchRow> searchBatches(String appId, String tenantId, String bizDate, String channelCode,
                                        int limit, long offset) {
        WhereClause where = buildBatchWhere(appId, tenantId, bizDate, channelCode);
        String sql = SELECT_BATCH + where.sql()
                + " ORDER BY created_at DESC, batch_no DESC LIMIT ? OFFSET ?";
        List<Object> args = new ArrayList<>(where.args());
        args.add(limit);
        args.add(offset);
        return jdbcTemplate.query(sql, this::mapBatchRow, args.toArray());
    }

    @Override
    public long countBatches(String appId, String tenantId, String bizDate, String channelCode) {
        WhereClause where = buildBatchWhere(appId, tenantId, bizDate, channelCode);
        Long count = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM payment_reconciliation_batch" + where.sql(),
                Long.class, where.args().toArray());
        return count == null ? 0L : count;
    }

    @Override
    public Optional<BatchRow> findBatch(String appId, String tenantId, String batchNo) {
        List<BatchRow> rows = jdbcTemplate.query(
                SELECT_BATCH + " WHERE batch_no = ? AND app_id = ? AND tenant_id = ?",
                this::mapBatchRow, batchNo, appId, tenantId);
        return rows.stream().findFirst();
    }

    @Override
    public List<DetailRow> listDetails(String batchNo) {
        return jdbcTemplate.query(
                "SELECT batch_no, payment_no, local_amount, channel_amount, diff_type, remark, created_at"
                        + " FROM payment_reconciliation_detail WHERE batch_no = ? ORDER BY id",
                this::mapDetailRow, batchNo);
    }

    private WhereClause buildBatchWhere(String appId, String tenantId, String bizDate, String channelCode) {
        StringBuilder sql = new StringBuilder(" WHERE app_id = ? AND tenant_id = ?");
        List<Object> args = new ArrayList<>();
        args.add(appId);
        args.add(tenantId);
        if (bizDate != null && !bizDate.isBlank()) {
            sql.append(" AND biz_date = ?");
            args.add(bizDate.trim());
        }
        if (channelCode != null && !channelCode.isBlank()) {
            sql.append(" AND channel_code = ?");
            args.add(channelCode.trim());
        }
        return new WhereClause(sql.toString(), args);
    }

    private BatchRow mapBatchRow(ResultSet rs, int rowNum) throws SQLException {
        return new BatchRow(
                rs.getString("batch_no"),
                rs.getString("app_id"),
                rs.getString("tenant_id"),
                rs.getString("biz_date"),
                rs.getString("channel_code"),
                rs.getInt("total_count"),
                rs.getInt("matched_count"),
                rs.getInt("mismatched_count"),
                rs.getString("status"),
                JdbcTimes.toInstant(rs, "created_at"),
                JdbcTimes.toInstant(rs, "finished_at"));
    }

    private DetailRow mapDetailRow(ResultSet rs, int rowNum) throws SQLException {
        return new DetailRow(
                rs.getString("batch_no"),
                rs.getString("payment_no"),
                rs.getLong("local_amount"),
                rs.getLong("channel_amount"),
                rs.getString("diff_type"),
                rs.getString("remark"),
                JdbcTimes.toInstant(rs, "created_at"));
    }

    private record WhereClause(String sql, List<Object> args) {
    }
}
