package com.acme.trade.payment.infrastructure.persistence;

import com.acme.trade.payment.domain.port.ReconciliationRepository;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import java.time.Instant;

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
}
