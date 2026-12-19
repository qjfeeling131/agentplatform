package com.acme.trade.payment.application.view;

import java.time.Instant;

/**
 * 对账明细视图。字段与 payment_reconciliation_detail 表列一一对应
 * （id 为内部代理主键，不对外暴露）。金额单位为分。
 */
public record ReconciliationDetailView(
        String batchNo,
        String paymentNo,
        long localAmount,
        long channelAmount,
        String diffType,
        String remark,
        Instant createdAt) {
}
