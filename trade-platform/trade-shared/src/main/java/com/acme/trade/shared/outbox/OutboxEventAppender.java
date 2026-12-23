package com.acme.trade.shared.outbox;

import com.acme.trade.shared.event.TradeEvent;

import java.util.List;
import java.util.Objects;

/**
 * 领域事件写入 Outbox 的通用装配器。
 *
 * <p>必须在业务事务内调用，保证业务状态与事件记录同时提交或同时回滚。</p>
 *
 * <p>V1.1：从 {@link TradeEvent} 元数据填充 appId/tenantId/aggregateVersion；
 * aggregateVersion 为 0 时由 JDBC 存储侧在同事务内按同聚合 MAX(version)+1 分配。
 * exchange/routingKey 不在此层决定，由发布传输层按事件类型约定补全。</p>
 */
public final class OutboxEventAppender {

    private final OutboxStore outboxStore;
    private final DomainEventSerializer serializer;

    public OutboxEventAppender(OutboxStore outboxStore, DomainEventSerializer serializer) {
        this.outboxStore = Objects.requireNonNull(outboxStore, "outboxStore 不能为空");
        this.serializer = Objects.requireNonNull(serializer, "serializer 不能为空");
    }

    public void append(TradeEvent event) {
        outboxStore.append(new OutboxMessage(
                event.eventId(),
                event.aggregateType(),
                event.aggregateId(),
                event.eventType(),
                serializer.serialize(event),
                event.occurredAt(),
                event.appId(),
                event.tenantId(),
                event.aggregateVersion(),
                null,
                null));
    }

    public void appendAll(List<? extends TradeEvent> events) {
        for (TradeEvent event : events) {
            append(event);
        }
    }
}
