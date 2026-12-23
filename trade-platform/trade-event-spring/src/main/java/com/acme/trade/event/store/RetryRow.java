package com.acme.trade.event.store;

import java.time.Instant;

/**
 * event_retry 表行（消费失败延迟重试）。
 */
public record RetryRow(
        long id,
        String consumerName,
        String eventId,
        String eventType,
        String exchangeName,
        String routingKey,
        String envelopePayload,
        int attempts,
        int maxAttempts,
        String status,
        String lastError,
        Instant nextRetryAt,
        Instant createdAt,
        Instant updatedAt) {
}
