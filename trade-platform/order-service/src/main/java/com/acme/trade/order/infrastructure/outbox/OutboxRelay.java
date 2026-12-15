package com.acme.trade.order.infrastructure.outbox;

import com.acme.trade.order.infrastructure.webhook.JdbcWebhookDeliveryStore;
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
import java.util.Optional;

/**
 * Outbox 继电器：把待投递事件转为 Webhook 投递记录。
 *
 * <p>首期不引入消息中间件，采用 Outbox + 调度轮询实现可靠投递；后续可平滑替换为 MQ 生产者。</p>
 */
@Component
public class OutboxRelay {

    private static final Logger log = LoggerFactory.getLogger(OutboxRelay.class);
    private static final int MAX_BACKOFF_SECONDS = 3600;

    private final OutboxStore outboxStore;
    private final JdbcWebhookDeliveryStore webhookDeliveryStore;
    private final Clock clock;
    private final int batchSize;

    public OutboxRelay(OutboxStore outboxStore,
                       JdbcWebhookDeliveryStore webhookDeliveryStore,
                       Clock clock,
                       @Value("${trade.outbox.batch-size:100}") int batchSize) {
        this.outboxStore = outboxStore;
        this.webhookDeliveryStore = webhookDeliveryStore;
        this.clock = clock;
        this.batchSize = batchSize;
    }

    @Scheduled(fixedDelayString = "${trade.outbox.relay-interval-ms:1000}")
    public void relay() {
        Instant now = clock.instant();
        List<OutboxMessage> messages = outboxStore.fetchDispatchable(batchSize, now);
        for (OutboxMessage message : messages) {
            try {
                enqueueWebhook(message, now);
                outboxStore.markDispatched(message.eventId(), now);
            } catch (RuntimeException e) {
                Instant nextAttempt = now.plusSeconds(backoffSeconds(1));
                outboxStore.markFailed(message.eventId(), nextAttempt, e.getMessage());
                log.error("Outbox 事件投递失败 eventId={} eventType={}", message.eventId(), message.eventType(), e);
            }
        }
    }

    private void enqueueWebhook(OutboxMessage message, Instant now) {
        Optional<String> notifyUrl = webhookDeliveryStore.findNotifyUrl(message.aggregateId());
        if (notifyUrl.isEmpty()) {
            log.debug("订单未配置回调地址，跳过 Webhook eventId={} orderNo={}",
                    message.eventId(), message.aggregateId());
            return;
        }
        webhookDeliveryStore.enqueue(message.eventId(), message.eventType(), message.aggregateId(),
                notifyUrl.get(), message.payload(), now);
        log.info("Webhook 投递记录已创建 eventId={} eventType={} target={}",
                message.eventId(), message.eventType(), notifyUrl.get());
    }

    private long backoffSeconds(int attempt) {
        return Math.min(MAX_BACKOFF_SECONDS, 1L << Math.min(attempt, 10));
    }
}
