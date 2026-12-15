package com.acme.trade.payment.domain.port;

import java.time.Instant;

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
}
