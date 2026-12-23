package com.acme.trade.payment.infrastructure.webhook;

import com.acme.trade.payment.infrastructure.security.AesGcmCredentialCipher;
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
 * 支付/退款事件业务回调投递器（V1.1）。
 *
 * <p>签名串升级为 {@code timestamp.nonce.eventId.payload}，发送 {@code X-Webhook-Nonce} 头；
 * nonce 在首次入队时生成并持久化，重试保持不变，便于接收端防重放。</p>
 *
 * <p>签名密钥优先使用 {@code webhook_endpoint.secret_ciphertext} 中按应用配置的 AES-GCM 密文
 * （解密后使用），未配置时回退全局 {@code trade.webhook.secret}。</p>
 */
@Component
public class PaymentWebhookDispatcher {

    private static final Logger log = LoggerFactory.getLogger(PaymentWebhookDispatcher.class);
    private static final int MAX_BACKOFF_SECONDS = 600;

    private final JdbcPaymentWebhookStore webhookStore;
    private final Clock clock;
    private final RestClient restClient;
    private final String globalSigningSecret;
    private final AesGcmCredentialCipher credentialCipher;
    private final int batchSize;
    private final int maxAttempts;

    public PaymentWebhookDispatcher(
            JdbcPaymentWebhookStore webhookStore,
            Clock clock,
            AesGcmCredentialCipher credentialCipher,
            @Value("${trade.webhook.secret}") String globalSigningSecret,
            @Value("${trade.webhook.batch-size:50}") int batchSize,
            @Value("${trade.webhook.max-attempts:8}") int maxAttempts,
            @Value("${trade.webhook.connect-timeout-ms:2000}") int connectTimeoutMs,
            @Value("${trade.webhook.read-timeout-ms:5000}") int readTimeoutMs) {
        this.webhookStore = webhookStore;
        this.clock = clock;
        this.credentialCipher = credentialCipher;
        this.globalSigningSecret = globalSigningSecret;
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
                int statusCode = post(delivery, now);
                webhookStore.markDelivered(delivery.id(), clock.instant(),
                        "HTTP " + statusCode, statusCode);
                log.info("业务回调成功 eventId={} appId={} target={} status={}",
                        delivery.eventId(), delivery.appId(), delivery.targetUrl(), statusCode);
            } catch (RuntimeException e) {
                onFailure(delivery, now, e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage());
            }
        }
    }

    private int post(Delivery delivery, Instant now) {
        long timestamp = now.getEpochSecond();
        String nonce = delivery.nonce() == null ? "" : delivery.nonce();
        String secret = resolveSigningSecret(delivery);
        String signature = Hashing.hmacSha256Hex(secret,
                timestamp + "." + nonce + "." + delivery.eventId() + "." + delivery.payload());
        return restClient.post()
                .uri(delivery.targetUrl())
                .contentType(MediaType.APPLICATION_JSON)
                .header("X-Webhook-Event-Id", delivery.eventId())
                .header("X-Webhook-Event-Type", delivery.eventType())
                .header("X-Webhook-Timestamp", String.valueOf(timestamp))
                .header("X-Webhook-Nonce", nonce)
                .header("X-Webhook-Signature", signature)
                .header("X-Webhook-Attempt", String.valueOf(delivery.attempts() + 1))
                .body(delivery.payload())
                .retrieve()
                .toBodilessEntity()
                .getStatusCode()
                .value();
    }

    /**
     * 端点配置了每应用密钥密文则解密使用；否则回退全局密钥。
     * 密文存在但解密失败时抛出，让该投递进入重试，而不是静默使用错误密钥。
     */
    private String resolveSigningSecret(Delivery delivery) {
        String ciphertext = webhookStore.findEndpointSecretCiphertext(delivery.appId(), delivery.targetUrl());
        if (ciphertext == null || ciphertext.isBlank()) {
            return globalSigningSecret;
        }
        return credentialCipher.decrypt(ciphertext);
    }

    private void onFailure(Delivery delivery, Instant now, String error) {
        int attempts = delivery.attempts() + 1;
        Instant nextAttempt = now.plusSeconds(backoffSeconds(attempts));
        Integer responseCode = extractHttpStatus(error);
        webhookStore.markFailed(delivery.id(), attempts, nextAttempt, maxAttempts, error, responseCode);
        if (attempts >= maxAttempts) {
            log.error("业务回调进入死信 eventId={} appId={} error={}",
                    delivery.eventId(), delivery.appId(), error);
        } else {
            log.warn("业务回调失败，{} 秒后重试 eventId={} attempt={} error={}",
                    backoffSeconds(attempts), delivery.eventId(), attempts, error);
        }
    }

    private static Integer extractHttpStatus(String error) {
        if (error == null) {
            return null;
        }
        // RestClient 异常消息通常包含 "404 Not Found" / "500 Internal Server Error"
        for (String token : error.replaceAll("[^0-9]", " ").trim().split("\\s+")) {
            if (token.length() == 3) {
                int code = Integer.parseInt(token);
                if (code >= 400 && code < 600) {
                    return code;
                }
            }
        }
        return null;
    }

    private long backoffSeconds(int attempt) {
        return Math.min(MAX_BACKOFF_SECONDS, 1L << Math.min(attempt, 10));
    }
}
