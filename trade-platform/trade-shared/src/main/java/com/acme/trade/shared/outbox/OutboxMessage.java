package com.acme.trade.shared.outbox;

import java.time.Instant;

/**
 * Outbox 事件记录。
 *
 * <p>事件与业务数据在同一本地事务内写入 outbox 表，由后台继电器异步投递，保证“业务落库”与“事件不丢”一致。</p>
 *
 * @param eventId       事件唯一标识（下游幂等依据）
 * @param aggregateType 聚合类型，如 ORDER / PAYMENT / REFUND
 * @param aggregateId   聚合标识，如 orderNo
 * @param eventType     事件类型，如 order.created
 * @param payload       事件负载（JSON）
 * @param occurredAt    事件发生时间
 */
public record OutboxMessage(
        String eventId,
        String aggregateType,
        String aggregateId,
        String eventType,
        String payload,
        Instant occurredAt) {
}
