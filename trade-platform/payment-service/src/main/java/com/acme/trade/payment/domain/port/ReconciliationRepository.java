package com.acme.trade.payment.domain.port;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

/**
 * 对账批次与明细存储端口。
 *
 * <p>首期实现只做“本地支付成功流水入库 + 标记 MATCHED”，渠道账单文件解析为后续迭代。</p>
 */
public interface ReconciliationRepository {

    void insertBatch(String batchNo, String appId, String tenantId, String bizDate,
                     String channelCode, Instant createdAt);

    void finishBatch(String batchNo, int totalCount, int matchedCount, int mismatchedCount, Instant finishedAt);

    void insertDetail(String batchNo, String paymentNo, long localAmount, long channelAmount,
                      String status, String remark);

    /**
     * 批次后台分页查询（强制 app_id + tenant_id 隔离），排序 created_at DESC, batch_no DESC。
     */
    List<BatchRow> searchBatches(String appId, String tenantId, String bizDate, String channelCode,
                                 int limit, long offset);

    /**
     * 批次分页总数，条件与 {@link #searchBatches} 一致。
     */
    long countBatches(String appId, String tenantId, String bizDate, String channelCode);

    /**
     * 按批次号 + 上下文查询单个批次（租户隔离）。
     */
    Optional<BatchRow> findBatch(String appId, String tenantId, String batchNo);

    /**
     * 查询批次下的全部对账明细，按主键顺序返回。
     */
    List<DetailRow> listDetails(String batchNo);

    /**
     * 对账批次行投影。
     */
    record BatchRow(String batchNo,
                    String appId,
                    String tenantId,
                    String bizDate,
                    String channelCode,
                    int totalCount,
                    int matchedCount,
                    int mismatchedCount,
                    String status,
                    Instant createdAt,
                    Instant finishedAt) {
    }

    /**
     * 对账明细行投影，字段与 payment_reconciliation_detail 表列对应。
     */
    record DetailRow(String batchNo,
                     String paymentNo,
                     long localAmount,
                     long channelAmount,
                     String diffType,
                     String remark,
                     Instant createdAt) {
    }
}
