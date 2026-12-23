package com.acme.trade.payment.interfaces.rest;

import com.acme.trade.event.consume.ConsumptionOutcome;
import com.acme.trade.event.consume.EventConsumptionTemplate;
import com.acme.trade.event.envelope.EnvelopeCodec;
import com.acme.trade.payment.application.OrderCancellationHandler;
import com.acme.trade.payment.interfaces.rest.support.EventSignatureVerifier;
import com.acme.trade.shared.event.EventEnvelope;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

/**
 * 内部事件入口（HTTP 兜底通道）：接收订单中心推送的订单取消/关闭/补偿请求事件。
 *
 * <p>该入口不对外暴露，必须校验 HMAC 签名与时间戳；与 RabbitMQ 监听器共用同一个
 * {@link EventConsumptionTemplate} 与 consumer 名，因此无论事件从 MQ 还是 HTTP 到达，
 * 都由 inbox 唯一键保证同一 eventId 只处理一次。</p>
 */
@RestController
@RequestMapping("/internal/v1/events")
public class InternalOrderEventController {

    private final OrderCancellationHandler handler;
    private final EventSignatureVerifier signatureVerifier;
    private final EventConsumptionTemplate consumptionTemplate;
    private final EnvelopeCodec codec;

    public InternalOrderEventController(OrderCancellationHandler handler,
                                         EventSignatureVerifier signatureVerifier,
                                         EventConsumptionTemplate consumptionTemplate,
                                         EnvelopeCodec codec) {
        this.handler = handler;
        this.signatureVerifier = signatureVerifier;
        this.consumptionTemplate = consumptionTemplate;
        this.codec = codec;
    }

    @PostMapping(value = "/order", consumes = MediaType.APPLICATION_JSON_VALUE)
    public Map<String, Object> receive(
            @RequestHeader("X-Event-Id") String eventId,
            @RequestHeader("X-Event-Type") String eventType,
            @RequestHeader("X-Event-Timestamp") long timestamp,
            @RequestHeader("X-Event-Signature") String signature,
            @RequestBody String rawBody) {
        signatureVerifier.verify(timestamp, eventId, rawBody, signature);
        EventEnvelope envelope = codec.decodeIncoming(rawBody, eventId, eventType, "order-service");
        ConsumptionOutcome outcome = consumptionTemplate.consume(
                OrderCancellationHandler.CONSUMER_NAME, envelope, handler::handleEnvelope);
        return Map.of(
                "eventId", envelope.eventId(),
                "consumer", OrderCancellationHandler.CONSUMER_NAME,
                "outcome", outcome.name());
    }
}
