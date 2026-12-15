package com.acme.trade.payment.application.view;

import java.time.Instant;

/**
 * 对账批次视图。
 */
public record ReconciliationBatchView(
        String batchNo,
        String bizDate,
        String channelCode,
        int totalCount,
        int matchedCount,
        int mismatchedCount,
        Instant createdAt) {
}
