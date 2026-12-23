package com.acme.trade.shared.outbox;

import java.time.Instant;

/**
 * Outbox 事件记录。
 *
 * <p>事件与业务数据在同一本地事务内写入 outbox 表，由后台继电器异步投递，保证“业务落库”与“事件不丢”一致。</p>
 *
 * <p>V1.1 扩展：应用/租户元数据、聚合版本（顺序闸门）、目标 Exchange/RoutingKey（RabbitMQ 拓扑）。
 * 保留旧的 6 参构造器，未提供的新字段取 null/0 默认值，保证既有调用方与商品中心零改动编译。</p>
 *
 * @param eventId          事件唯一标识（下游幂等依据）
 * @param aggregateType    聚合类型，如 ORDER / PAYMENT / REFUND
 * @param aggregateId      聚合标识，如 orderNo
 * @param eventType        事件类型，如 order.created
 * @param payload          事件负载（JSON，保持原领域事件扁平结构）
 * @param occurredAt       事件发生时间
 * @param appId            所属应用 Id（可空）
 * @param tenantId         所属租户 Id（可空）
 * @param aggregateVersion 同聚合单调版本（0 表示由存储侧分配）
 * @param exchangeName     目标 MQ Exchange（可空，传输层按约定补全）
 * @param routingKey       目标 Routing Key（可空，传输层按 {@code <domain>.<eventType>} 补全）
 */
public record OutboxMessage(
        String eventId,
        String aggregateType,
        String aggregateId,
        String eventType,
        String payload,
        Instant occurredAt,
        String appId,
        String tenantId,
        long aggregateVersion,
        String exchangeName,
        String routingKey) {

    /**
     * V1 兼容构造器：仅含最初 6 个字段，扩展字段全部取默认值。
     */
    public OutboxMessage(
            String eventId,
            String aggregateType,
            String aggregateId,
            String eventType,
            String payload,
            Instant occurredAt) {
        this(eventId, aggregateType, aggregateId, eventType, payload, occurredAt,
                null, null, 0L, null, null);
    }
}
