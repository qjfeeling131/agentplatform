package com.acme.trade.payment.infrastructure.outbox;

import com.acme.trade.event.backoff.BackoffPolicy;
import com.acme.trade.event.config.EventBusProperties;
import com.acme.trade.event.envelope.EnvelopeCodec;
import com.acme.trade.event.envelope.EnvelopeFactory;
import com.acme.trade.event.publish.EventBusPublisher;
import com.acme.trade.event.topology.TradeTopology;
import com.acme.trade.payment.infrastructure.webhook.JdbcPaymentWebhookStore;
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
 * 支付中心 Outbox 继电器（V1.1）。
 *
 * <p>每轮先回收僵死锁并以 claim 语义抢占一批事件（PENDING→PROCESSING），随后：</p>
 * <ol>
 *   <li>幂等登记业务 Webhook 投递记录（支付/退款回调给商户系统）；</li>
 *   <li>RabbitMQ 模式：把完整 {@link EventEnvelope} 发布到对应 Topic 交换机并等待 confirm；
 *       HTTP 模式（默认/测试）：沿用旧 HMAC 内部通道 {@link OrderCenterEventForwarder}
 *       推送到订单中心 {@code /internal/v1/events/payment}；</li>
 *   <li>全部成功后 markPublished；任一失败按指数退避 markFailed，由下轮重新抢占。</li>
 * </ol>
 */
@Component
public class PaymentOutboxRelay {

    private static final Logger log = LoggerFactory.getLogger(PaymentOutboxRelay.class);
    private static final String SOURCE = "payment-service";

    private final OutboxStore outboxStore;
    private final OrderCenterEventForwarder orderCenterForwarder;
    private final JdbcPaymentWebhookStore webhookStore;
    private final Clock clock;
    private final EventBusProperties properties;
    private final ObjectProvider<EventBusPublisher> publisherProvider;
    private final BackoffPolicy backoffPolicy;
    private final EnvelopeCodec envelopeCodec;

    /** 进程内失败次数，用于指数退避；DB attempts 仍为死信阈值的权威计数。 */
    private final Map<String, Integer> transientAttempts = new ConcurrentHashMap<>();

    public PaymentOutboxRelay(OutboxStore outboxStore,
                              OrderCenterEventForwarder orderCenterForwarder,
                              JdbcPaymentWebhookStore webhookStore,
                              Clock clock,
                              EventBusProperties properties,
                              ObjectProvider<EventBusPublisher> publisherProvider,
                              BackoffPolicy backoffPolicy,
                              EnvelopeCodec envelopeCodec) {
        this.outboxStore = outboxStore;
        this.orderCenterForwarder = orderCenterForwarder;
        this.webhookStore = webhookStore;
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
                enqueueBusinessWebhook(message, now);
                if (publisher != null) {
                    publishToBroker(publisher, message);
                } else if (orderCenterForwarder.supports(message.eventType())) {
                    // HTTP 兼容通道（transport=http，默认/测试/未部署 RabbitMQ 的环境）
                    orderCenterForwarder.forward(message);
                }
                outboxStore.markPublished(message.eventId(), clock.instant());
                transientAttempts.remove(message.eventId());
            } catch (RuntimeException e) {
                int attempt = transientAttempts.merge(message.eventId(), 1, Integer::sum);
                long delayMs = backoffPolicy.delayMillis(attempt);
                Instant nextAttempt = clock.instant().plusMillis(delayMs);
                outboxStore.markFailed(message.eventId(), nextAttempt, e.getMessage());
                log.error("支付事件投递失败，{}ms 后重试 eventId={} eventType={} attempt={}",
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

    private void enqueueBusinessWebhook(OutboxMessage message, Instant now) {
        String appId = webhookStore.findAppId(message.aggregateType(), message.aggregateId());
        if (appId == null) {
            return;
        }
        for (String url : webhookStore.findEndpointUrls(appId)) {
            boolean inserted = webhookStore.enqueue(
                    message.eventId(), message.eventType(), appId, url, message.payload(), now);
            if (inserted) {
                log.debug("业务 Webhook 投递记录已创建 eventId={} appId={} target={}",
                        message.eventId(), appId, url);
            }
        }
    }
}
