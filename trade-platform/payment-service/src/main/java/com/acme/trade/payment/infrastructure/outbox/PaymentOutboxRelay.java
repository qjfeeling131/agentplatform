package com.acme.trade.payment.infrastructure.outbox;

import com.acme.trade.payment.infrastructure.webhook.JdbcPaymentWebhookStore;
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
 * 支付中心 Outbox 继电器：事件先推送订单中心，再登记业务回调，最后标记已投递。
 */
@Component
public class PaymentOutboxRelay {

    private static final Logger log = LoggerFactory.getLogger(PaymentOutboxRelay.class);
    private static final int MAX_BACKOFF_SECONDS = 3600;

    private final OutboxStore outboxStore;
    private final OrderCenterEventForwarder orderCenterForwarder;
    private final JdbcPaymentWebhookStore webhookStore;
    private final Clock clock;
    private final int batchSize;

    public PaymentOutboxRelay(OutboxStore outboxStore,
                              OrderCenterEventForwarder orderCenterForwarder,
                              JdbcPaymentWebhookStore webhookStore,
                              Clock clock,
                              @Value("${trade.outbox.batch-size:100}") int batchSize) {
        this.outboxStore = outboxStore;
        this.orderCenterForwarder = orderCenterForwarder;
        this.webhookStore = webhookStore;
        this.clock = clock;
        this.batchSize = batchSize;
    }

    @Scheduled(fixedDelayString = "${trade.outbox.relay-interval-ms:1000}")
    public void relay() {
        Instant now = clock.instant();
        List<OutboxMessage> messages = outboxStore.fetchDispatchable(batchSize, now);
        for (OutboxMessage message : messages) {
            try {
                if (orderCenterForwarder.supports(message.eventType())) {
                    orderCenterForwarder.forward(message);
                }
                enqueueBusinessWebhook(message, now);
                outboxStore.markDispatched(message.eventId(), now);
            } catch (RuntimeException e) {
                Instant nextAttempt = now.plusSeconds(backoffSeconds(1));
                outboxStore.markFailed(message.eventId(), nextAttempt, e.getMessage());
                log.error("支付事件投递失败 eventId={} eventType={}", message.eventId(), message.eventType(), e);
            }
        }
    }

    private void enqueueBusinessWebhook(OutboxMessage message, Instant now) {
        String appId = webhookStore.findAppId(message.aggregateType(), message.aggregateId());
        if (appId == null) {
            return;
        }
        for (String url : webhookStore.findEndpointUrls(appId)) {
            webhookStore.enqueue(message.eventId(), message.eventType(), appId, url, message.payload(), now);
        }
    }

    private long backoffSeconds(int attempt) {
        return Math.min(MAX_BACKOFF_SECONDS, 1L << Math.min(attempt, 10));
    }
}
