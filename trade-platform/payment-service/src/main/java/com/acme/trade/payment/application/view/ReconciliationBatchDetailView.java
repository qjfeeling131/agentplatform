package com.acme.trade.payment.application.view;

import java.time.Instant;
import java.util.List;

/**
 * 对账批次详情视图：批次 7 个对外字段 + 批次下全部明细。
 */
public record ReconciliationBatchDetailView(
        String batchNo,
        String bizDate,
        String channelCode,
        int totalCount,
        int matchedCount,
        int mismatchedCount,
        Instant createdAt,
        List<ReconciliationDetailView> details) {
}
