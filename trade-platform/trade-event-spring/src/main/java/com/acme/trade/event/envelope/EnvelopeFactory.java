package com.acme.trade.event.envelope;

import com.acme.trade.event.web.TraceIdFilter;
import com.acme.trade.shared.event.EventEnvelope;
import com.acme.trade.shared.outbox.OutboxMessage;

import java.time.Instant;

/**
 * 发布侧信封装配：从 Outbox 行（含原领域 JSON payload）构造 V1.1 Envelope。
 */
public final class EnvelopeFactory {

    private EnvelopeFactory() {
    }

    public static EventEnvelope fromOutbox(OutboxMessage message, String source) {
        Instant now = Instant.now();
        return EventEnvelope.builder()
                .eventId(message.eventId())
                .eventType(message.eventType())
                .eventVersion(1)
                .source(source)
                .tenantId(message.tenantId())
                .appId(message.appId())
                .aggregateType(message.aggregateType())
                .aggregateId(message.aggregateId())
                .aggregateVersion(message.aggregateVersion())
                .occurredAt(message.occurredAt() == null ? now : message.occurredAt())
                .publishedAt(now)
                .traceId(TraceIdFilter.currentTraceId())
                .dataJson(message.payload())
                .build();
    }
}
