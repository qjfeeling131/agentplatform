package com.acme.trade.payment.infrastructure.webhook;

import com.acme.trade.payment.infrastructure.webhook.JdbcPaymentWebhookStore.Delivery;
import com.acme.trade.shared.util.Hashing;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.MediaType;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;

import java.time.Clock;
import java.time.Instant;
import java.util.List;

/**
 * 支付/退款事件业务回调投递器（签名 + 指数退避重试 + 死信）。
 */
@Component
public class PaymentWebhookDispatcher {

    private static final Logger log = LoggerFactory.getLogger(PaymentWebhookDispatcher.class);
    private static final int MAX_BACKOFF_SECONDS = 600;

    private final JdbcPaymentWebhookStore webhookStore;
    private final Clock clock;
    private final RestClient restClient;
    private final String signingSecret;
    private final int batchSize;
    private final int maxAttempts;

    public PaymentWebhookDispatcher(
            JdbcPaymentWebhookStore webhookStore,
            Clock clock,
            @Value("${trade.webhook.secret}") String signingSecret,
            @Value("${trade.webhook.batch-size:50}") int batchSize,
            @Value("${trade.webhook.max-attempts:8}") int maxAttempts,
            @Value("${trade.webhook.connect-timeout-ms:2000}") int connectTimeoutMs,
            @Value("${trade.webhook.read-timeout-ms:5000}") int readTimeoutMs) {
        this.webhookStore = webhookStore;
        this.clock = clock;
        this.signingSecret = signingSecret;
        this.batchSize = batchSize;
        this.maxAttempts = maxAttempts;

        SimpleClientHttpRequestFactory requestFactory = new SimpleClientHttpRequestFactory();
        requestFactory.setConnectTimeout(connectTimeoutMs);
        requestFactory.setReadTimeout(readTimeoutMs);
        this.restClient = RestClient.builder().requestFactory(requestFactory).build();
    }

    @Scheduled(fixedDelayString = "${trade.webhook.dispatch-interval-ms:2000}")
    public void dispatch() {
        Instant now = clock.instant();
        List<Delivery> deliveries = webhookStore.fetchDue(now, batchSize);
        for (Delivery delivery : deliveries) {
            try {
                long timestamp = now.getEpochSecond();
                String signature = Hashing.hmacSha256Hex(signingSecret,
                        timestamp + "." + delivery.eventId() + "." + delivery.payload());
                restClient.post()
                        .uri(delivery.targetUrl())
                        .contentType(MediaType.APPLICATION_JSON)
                        .header("X-Webhook-Event-Id", delivery.eventId())
                        .header("X-Webhook-Event-Type", delivery.eventType())
                        .header("X-Webhook-Timestamp", String.valueOf(timestamp))
                        .header("X-Webhook-Signature", signature)
                        .header("X-Webhook-Attempt", String.valueOf(delivery.attempts() + 1))
                        .body(delivery.payload())
                        .retrieve()
                        .toBodilessEntity();
                webhookStore.markDelivered(delivery.id(), clock.instant(), "2xx");
                log.info("业务回调成功 eventId={} target={}", delivery.eventId(), delivery.targetUrl());
            } catch (RuntimeException e) {
                int attempts = delivery.attempts() + 1;
                Instant nextAttempt = now.plusSeconds(backoffSeconds(attempts));
                String error = e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage();
                webhookStore.markFailed(delivery.id(), attempts, nextAttempt, maxAttempts, error);
                if (attempts >= maxAttempts) {
                    log.error("业务回调进入死信 eventId={} error={}", delivery.eventId(), error);
                } else {
                    log.warn("业务回调失败，{} 秒后重试 eventId={} attempt={}",
                            backoffSeconds(attempts), delivery.eventId(), attempts);
                }
            }
        }
    }

    private long backoffSeconds(int attempt) {
        return Math.min(MAX_BACKOFF_SECONDS, 1L << Math.min(attempt, 10));
    }
}
