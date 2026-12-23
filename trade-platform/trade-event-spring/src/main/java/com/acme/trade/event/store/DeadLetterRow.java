package com.acme.trade.event.store;

import java.time.Instant;

/**
 * event_dead_letter 表行（应用层死信审计 + 人工重放）。
 */
public record DeadLetterRow(
        long id,
        String eventId,
        String consumerName,
        String eventType,
        String exchangeName,
        String routingKey,
        String envelopePayload,
        String failureReason,
        int retryCount,
        String status,
        int replayCount,
        String replayedBy,
        Instant createdAt,
        Instant replayedAt) {
}
