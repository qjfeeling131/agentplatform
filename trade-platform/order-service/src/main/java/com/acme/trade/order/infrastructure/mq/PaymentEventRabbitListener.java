package com.acme.trade.order.infrastructure.mq;

import com.acme.trade.event.consume.ConsumptionOutcome;
import com.acme.trade.event.consume.EventConsumptionTemplate;
import com.acme.trade.event.envelope.EnvelopeCodec;
import com.acme.trade.event.store.EventBusJdbcStore;
import com.acme.trade.event.topology.TradeTopology;
import com.acme.trade.event.web.TraceIdFilter;
import com.acme.trade.order.application.OrderPaymentEventHandler;
import com.acme.trade.shared.event.EventEnvelope;
import com.rabbitmq.client.Channel;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;
import org.springframework.amqp.rabbit.annotation.RabbitListener;
import org.springframework.boot.autoconfigure.condition.ConditionalOnExpression;
import org.springframework.stereotype.Component;

import java.time.Instant;

/**
 * 订单中心消费支付/退款事件的 RabbitMQ 监听器（V1.1）。
 *
 * <p>队列 {@link TradeTopology#ORDER_PAYMENT_QUEUE}，手动 ACK：</p>
 * <ul>
 *   <li>正常/重复/已安排重试/已入应用 DLQ：业务边界返回后统一 ACK（重试由 event_retry 调度器重发）；</li>
 *   <li>毒消息（无法解析）：写 event_dead_letter 后 {@code basicReject(requeue=false)}，进入 broker DLQ；</li>
 *   <li>消费边界本身抛致命基础设施异常：{@code basicNack(requeue=true)}，由 broker 重投。</li>
 * </ul>
 */
@Component
@ConditionalOnExpression("${trade.events.mq.enabled:false} and '${trade.events.transport:http}' == 'rabbitmq'")
public class PaymentEventRabbitListener {

    private static final Logger log = LoggerFactory.getLogger(PaymentEventRabbitListener.class);

    private final EventConsumptionTemplate consumptionTemplate;
    private final EnvelopeCodec codec;
    private final EventBusJdbcStore eventBusStore;
    private final OrderPaymentEventHandler handler;

    public PaymentEventRabbitListener(EventConsumptionTemplate consumptionTemplate,
                                      EnvelopeCodec codec,
                                      EventBusJdbcStore eventBusStore,
                                      OrderPaymentEventHandler handler) {
        this.consumptionTemplate = consumptionTemplate;
        this.codec = codec;
        this.eventBusStore = eventBusStore;
        this.handler = handler;
    }

    @RabbitListener(queues = TradeTopology.ORDER_PAYMENT_QUEUE, ackMode = "MANUAL")
    public void onMessage(String body,
                          Channel channel,
                          @org.springframework.messaging.handler.annotation.Header(
                                  value = "amqp_deliveryTag", required = false) Long deliveryTag,
                          @org.springframework.messaging.handler.annotation.Header(
                                  value = "amqp_receivedRoutingKey", required = false) String routingKey) {
        long tag = deliveryTag == null ? -1L : deliveryTag;
        EventEnvelope envelope;
        try {
            envelope = codec.decodeIncoming(body, null, null, "payment-service");
        } catch (RuntimeException poison) {
            log.error("收到无法解析的毒消息，转入 broker DLQ routingKey={}", routingKey, poison);
            try {
                eventBusStore.insertDeadLetter("UNPARSEABLE-" + tag,
                        OrderPaymentEventHandler.CONSUMER_NAME, null,
                        TradeTopology.PAYMENT_EXCHANGE, routingKey, clip(body),
                        "POISON_MESSAGE: " + poison.getMessage(), 0, Instant.now());
            } catch (RuntimeException dbError) {
                log.error("毒消息 DLQ 台账写入失败，仍拒绝消息", dbError);
            }
            reject(channel, tag, false);
            return;
        }

        if (envelope.traceId() != null && !envelope.traceId().isBlank()) {
            MDC.put(TraceIdFilter.MDC_KEY, envelope.traceId());
        }
        try {
            ConsumptionOutcome outcome = consumptionTemplate.consume(
                    OrderPaymentEventHandler.CONSUMER_NAME, envelope, handler::handleEnvelope);
            log.debug("MQ 事件处理完成 outcome={} eventId={}", outcome, envelope.eventId());
            ack(channel, tag);
        } catch (RuntimeException fatal) {
            // 台账/DB 不可用等致命错误：不 ACK，requeue 让 broker 重投
            log.error("消费边界致命错误，消息重新入队 eventId={}", envelope.eventId(), fatal);
            nack(channel, tag, true);
        } finally {
            MDC.remove(TraceIdFilter.MDC_KEY);
        }
    }

    private static void ack(Channel channel, long tag) {
        try {
            channel.basicAck(tag, false);
        } catch (Exception e) {
            log.error("basicAck 失败 tag={}", tag, e);
        }
    }

    private static void reject(Channel channel, long tag, boolean requeue) {
        try {
            channel.basicReject(tag, requeue);
        } catch (Exception e) {
            log.error("basicReject 失败 tag={}", tag, e);
        }
    }

    private static void nack(Channel channel, long tag, boolean requeue) {
        try {
            channel.basicNack(tag, false, requeue);
        } catch (Exception e) {
            log.error("basicNack 失败 tag={}", tag, e);
        }
    }

    private static String clip(String body) {
        if (body == null) {
            return null;
        }
        return body.length() <= 16000 ? body : body.substring(0, 16000);
    }
}
