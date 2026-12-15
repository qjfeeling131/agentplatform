package com.acme.trade.payment.infrastructure.outbox;

import com.acme.trade.shared.outbox.OutboxMessage;
import com.acme.trade.shared.util.Hashing;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.MediaType;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;

import java.time.Clock;
import java.util.Set;

/**
 * 把支付中心事件推送到订单中心内部接口（HMAC 签名 + 时间戳）。
 *
 * <p>订单中心负责最终的状态落库与业务回调，支付中心不直接修改订单库。</p>
 */
@Component
public class OrderCenterEventForwarder {

    private static final Logger log = LoggerFactory.getLogger(OrderCenterEventForwarder.class);

    private static final Set<String> ORDER_RELEVANT_EVENTS = Set.of(
            "payment.created", "payment.succeeded", "refund.processing", "refund.succeeded");

    private final RestClient restClient;
    private final Clock clock;
    private final String sharedSecret;

    public OrderCenterEventForwarder(
            @Value("${trade.order-center.base-url}") String baseUrl,
            @Value("${trade.internal.shared-secret}") String sharedSecret,
            @Value("${trade.order-center.connect-timeout-ms:2000}") int connectTimeoutMs,
            @Value("${trade.order-center.read-timeout-ms:5000}") int readTimeoutMs,
            Clock clock) {
        SimpleClientHttpRequestFactory requestFactory = new SimpleClientHttpRequestFactory();
        requestFactory.setConnectTimeout(connectTimeoutMs);
        requestFactory.setReadTimeout(readTimeoutMs);
        this.restClient = RestClient.builder().baseUrl(baseUrl).requestFactory(requestFactory).build();
        this.sharedSecret = sharedSecret;
        this.clock = clock;
    }

    public boolean supports(String eventType) {
        return ORDER_RELEVANT_EVENTS.contains(eventType);
    }

    public void forward(OutboxMessage message) {
        long timestamp = clock.instant().getEpochSecond();
        String signature = Hashing.hmacSha256Hex(sharedSecret,
                timestamp + "." + message.eventId() + "." + message.payload());
        restClient.post()
                .uri("/internal/v1/events/payment")
                .contentType(MediaType.APPLICATION_JSON)
                .header("X-Event-Id", message.eventId())
                .header("X-Event-Type", message.eventType())
                .header("X-Event-Timestamp", String.valueOf(timestamp))
                .header("X-Event-Signature", signature)
                .body(message.payload())
                .retrieve()
                .toBodilessEntity();
        log.debug("支付事件已推送订单中心 eventId={} eventType={}", message.eventId(), message.eventType());
    }
}
