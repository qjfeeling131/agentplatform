package com.acme.trade.order.infrastructure.outbox;

import com.acme.trade.event.backoff.BackoffPolicy;
import com.acme.trade.event.config.EventBusProperties;
import com.acme.trade.event.envelope.EnvelopeCodec;
import com.acme.trade.event.envelope.EnvelopeFactory;
import com.acme.trade.event.publish.EventBusPublisher;
import com.acme.trade.event.topology.TradeTopology;
import com.acme.trade.order.infrastructure.webhook.JdbcWebhookDeliveryStore;
import com.acme.trade.shared.event.EventEnvelope;
import com.acme.trade.shared.outbox.OutboxMessage;
import com.acme.trade.shared.outbox.OutboxStore;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Outbox 继电器（V1.1）。
 *
 * <p>每轮先回收僵死锁并以 claim 语义抢占一批事件（PENDING→PROCESSING），随后：</p>
 * <ol>
 *   <li>幂等创建外部 Webhook 投递记录（接收端为业务系统，body 保持原领域 JSON）；</li>
 *   <li>RabbitMQ 模式下把完整 {@link EventEnvelope} 发布到对应 Topic 交换机并等待 confirm；
 *       HTTP 模式（默认/测试）跳过，沿用旧内部 HTTP 通道；</li>
 *   <li>全部成功后 markPublished；任一失败按指数退避 markFailed，由下轮重新抢占。</li>
 * </ol>
 */
@Component
public class OutboxRelay {

    private static final Logger log = LoggerFactory.getLogger(OutboxRelay.class);
    private static final String SOURCE = "order-service";

    private final OutboxStore outboxStore;
    private final JdbcWebhookDeliveryStore webhookDeliveryStore;
    private final Clock clock;
    private final EventBusProperties properties;
    private final ObjectProvider<EventBusPublisher> publisherProvider;
    private final BackoffPolicy backoffPolicy;
    private final EnvelopeCodec envelopeCodec;

    /** 进程内失败次数，用于指数退避；DB attempts 仍为死信阈值的权威计数。 */
    private final Map<String, Integer> transientAttempts = new ConcurrentHashMap<>();

    public OutboxRelay(OutboxStore outboxStore,
                       JdbcWebhookDeliveryStore webhookDeliveryStore,
                       Clock clock,
                       EventBusProperties properties,
                       ObjectProvider<EventBusPublisher> publisherProvider,
                       BackoffPolicy backoffPolicy,
                       EnvelopeCodec envelopeCodec) {
        this.outboxStore = outboxStore;
        this.webhookDeliveryStore = webhookDeliveryStore;
        this.clock = clock;
        this.properties = properties;
        this.publisherProvider = publisherProvider;
        this.backoffPolicy = backoffPolicy;
        this.envelopeCodec = envelopeCodec;
    }

    @Scheduled(fixedDelayString = "${trade.outbox.relay-interval-ms:1000}")
    public void relay() {
        Instant now = clock.instant();
        List<OutboxMessage> messages = outboxStore.claimPending(
                properties.getOwner(),
                properties.getClaimBatchSize(),
                now,
                properties.getLockStaleSeconds(),
                properties.isOrderingEnabled());
        if (messages.isEmpty()) {
            return;
        }
        EventBusPublisher publisher = publisherProvider.getIfAvailable();
        for (OutboxMessage message : messages) {
            try {
                enqueueWebhook(message, now);
                if (publisher != null) {
                    publishToBroker(publisher, message);
                }
                outboxStore.markPublished(message.eventId(), clock.instant());
                transientAttempts.remove(message.eventId());
            } catch (RuntimeException e) {
                int attempt = transientAttempts.merge(message.eventId(), 1, Integer::sum);
                long delayMs = backoffPolicy.delayMillis(attempt);
                Instant nextAttempt = clock.instant().plusMillis(delayMs);
                outboxStore.markFailed(message.eventId(), nextAttempt, e.getMessage());
                log.error("Outbox 事件投递失败，{}ms 后重试 eventId={} eventType={} attempt={}",
                        delayMs, message.eventId(), message.eventType(), attempt, e);
            }
        }
    }

    private void publishToBroker(EventBusPublisher publisher, OutboxMessage message) {
        try {
            EventEnvelope envelope = EnvelopeFactory.fromOutbox(message, SOURCE);
            String exchange = Optional.ofNullable(message.exchangeName())
                    .filter(s -> !s.isBlank())
                    .orElseGet(() -> TradeTopology.exchangeFor(message.eventType()));
            String routingKey = Optional.ofNullable(message.routingKey())
                    .filter(s -> !s.isBlank())
                    .orElseGet(() -> TradeTopology.routingKeyFor(message.eventType()));
            publisher.publish(exchange, routingKey, envelopeCodec.toJson(envelope));
        } catch (Exception e) {
            throw new RuntimeException("RabbitMQ 发布失败 eventId=" + message.eventId(), e);
        }
    }

    private void enqueueWebhook(OutboxMessage message, Instant now) {
        Optional<String> notifyUrl = webhookDeliveryStore.findNotifyUrl(message.aggregateId());
        if (notifyUrl.isEmpty()) {
            log.debug("订单未配置回调地址，跳过 Webhook eventId={} orderNo={}",
                    message.eventId(), message.aggregateId());
            return;
        }
        boolean inserted = webhookDeliveryStore.enqueue(message.eventId(), message.eventType(),
                message.aggregateId(), notifyUrl.get(), message.payload(), now);
        if (inserted) {
            log.info("Webhook 投递记录已创建 eventId={} eventType={} target={}",
                    message.eventId(), message.eventType(), notifyUrl.get());
        }
    }
}
