package com.acme.trade.order.infrastructure.webhook;

import com.acme.trade.order.infrastructure.webhook.JdbcWebhookDeliveryStore.WebhookDelivery;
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
 * Webhook 投递器：带签名、时间戳、事件ID 的指数退避重试。
 *
 * <p>业务系统必须按事件ID 去重，不能依赖“仅投递一次”。</p>
 */
@Component
public class WebhookDispatcher {

    private static final Logger log = LoggerFactory.getLogger(WebhookDispatcher.class);
    private static final int MAX_BACKOFF_SECONDS = 600;

    private final JdbcWebhookDeliveryStore deliveryStore;
    private final Clock clock;
    private final RestClient restClient;
    private final String signingSecret;
    private final int batchSize;
    private final int maxAttempts;

    public WebhookDispatcher(
            JdbcWebhookDeliveryStore deliveryStore,
            Clock clock,
            @Value("${trade.webhook.secret}") String signingSecret,
            @Value("${trade.webhook.batch-size:50}") int batchSize,
            @Value("${trade.webhook.max-attempts:8}") int maxAttempts,
            @Value("${trade.webhook.connect-timeout-ms:2000}") int connectTimeoutMs,
            @Value("${trade.webhook.read-timeout-ms:5000}") int readTimeoutMs) {
        this.deliveryStore = deliveryStore;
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
        List<WebhookDelivery> deliveries = deliveryStore.fetchDue(now, batchSize);
        for (WebhookDelivery delivery : deliveries) {
            try {
                post(delivery, now);
                deliveryStore.markDelivered(delivery.id(), clock.instant(), "2xx");
                log.info("Webhook 投递成功 eventId={} orderNo={} attempt={}",
                        delivery.eventId(), delivery.orderNo(), delivery.attempts() + 1);
            } catch (RuntimeException e) {
                onFailure(delivery, now, e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage());
            }
        }
    }

    private void post(WebhookDelivery delivery, Instant now) {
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
    }

    private void onFailure(WebhookDelivery delivery, Instant now, String error) {
        int attempts = delivery.attempts() + 1;
        Instant nextAttempt = now.plusSeconds(backoffSeconds(attempts));
        deliveryStore.markFailed(delivery.id(), attempts, nextAttempt, maxAttempts, error);
        if (attempts >= maxAttempts) {
            log.error("Webhook 投递达到最大重试次数，进入死信 eventId={} orderNo={} error={}",
                    delivery.eventId(), delivery.orderNo(), error);
        } else {
            log.warn("Webhook 投递失败，{} 秒后重试 eventId={} attempt={} error={}",
                    backoffSeconds(attempts), delivery.eventId(), attempts, error);
        }
    }

    private long backoffSeconds(int attempt) {
        return Math.min(MAX_BACKOFF_SECONDS, 1L << Math.min(attempt, 10));
    }
}
