package com.acme.trade.product.infrastructure.outbox;

import com.acme.trade.shared.outbox.OutboxMessage;
import com.acme.trade.shared.outbox.OutboxStore;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.Clock;
import java.time.Instant;
import java.util.List;

/**
 * 商品中心 Outbox 继电器：首期无下游 Webhook/MQ 订阅方，
 * 轮询 PENDING 事件、记录日志后标记 DISPATCHED；异常按退避标记失败。
 */
@Component
public class ProductOutboxRelay {

    private static final Logger log = LoggerFactory.getLogger(ProductOutboxRelay.class);
    private static final int MAX_BACKOFF_SECONDS = 3600;

    private final OutboxStore outboxStore;
    private final Clock clock;
    private final int batchSize;

    public ProductOutboxRelay(OutboxStore outboxStore,
                              Clock clock,
                              @Value("${trade.outbox.batch-size:100}") int batchSize) {
        this.outboxStore = outboxStore;
        this.clock = clock;
        this.batchSize = batchSize;
    }

    @Scheduled(fixedDelayString = "${trade.outbox.relay-interval-ms:1000}")
    public void relay() {
        Instant now = clock.instant();
        List<OutboxMessage> messages = outboxStore.fetchDispatchable(batchSize, now);
        for (OutboxMessage message : messages) {
            try {
                // 首期：仅记录投递日志并完成可靠投递闭环；后续可替换为 MQ/HTTP 派发。
                log.info("商品中心 Outbox 事件派发 eventId={} type={} aggregate={}/{} payload={}",
                        message.eventId(), message.eventType(),
                        message.aggregateType(), message.aggregateId(), message.payload());
                outboxStore.markDispatched(message.eventId(), now);
            } catch (RuntimeException e) {
                Instant nextAttempt = now.plusSeconds(backoffSeconds(1));
                outboxStore.markFailed(message.eventId(), nextAttempt, e.getMessage());
                log.error("Outbox 事件处理失败 eventId={} eventType={}",
                        message.eventId(), message.eventType(), e);
            }
        }
    }

    private long backoffSeconds(int attempt) {
        return Math.min(MAX_BACKOFF_SECONDS, 1L << Math.min(attempt, 10));
    }
}
