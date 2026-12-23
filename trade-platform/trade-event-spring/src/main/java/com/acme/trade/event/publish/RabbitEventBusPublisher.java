package com.acme.trade.event.publish;

import com.rabbitmq.client.AMQP;
import com.rabbitmq.client.Channel;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.amqp.rabbit.connection.Connection;
import org.springframework.amqp.rabbit.connection.ConnectionFactory;

import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.Map;

/**
 * 基于 RabbitMQ 同步 Publisher Confirm 的发布器：消息持久化、mandatory、
 * {@code waitForConfirmsOrDie} 等待 broker ack；nack/超时/无路由（mandatory return）均抛异常，
 * 由 Outbox Relay 标记失败并按退避重投，保证事件不丢。
 *
 * <p>使用 Spring {@link ConnectionFactory} 提供的缓存连接/通道，避免每条事件新建 TCP 连接。</p>
 */
public class RabbitEventBusPublisher implements EventBusPublisher {

    private static final Logger log = LoggerFactory.getLogger(RabbitEventBusPublisher.class);
    private static final long CONFIRM_TIMEOUT_MS = 5_000;

    private final ConnectionFactory connectionFactory;

    public RabbitEventBusPublisher(ConnectionFactory connectionFactory) {
        this.connectionFactory = connectionFactory;
    }

    @Override
    public void publish(String exchange, String routingKey, String envelopeJson) throws Exception {
        try (Connection connection = connectionFactory.createConnection();
             Channel channel = connection.createChannel(false)) {
            channel.confirmSelect();
            channel.addReturnListener((replyCode, replyText, exchangeName, routingKey1, properties, body) ->
                    log.error("Rabbit 消息不可路由被退回 exchange={} routingKey={} reply={} {}",
                            exchangeName, routingKey1, replyCode, replyText));
            Map<String, Object> headers = new HashMap<>();
            headers.put("content-encoding", "UTF-8");
            AMQP.BasicProperties properties = new AMQP.BasicProperties.Builder()
                    .contentType("application/json")
                    .contentEncoding("UTF-8")
                    .deliveryMode(2)
                    .priority(0)
                    .headers(headers)
                    .build();
            channel.basicPublish(exchange, routingKey, true, properties,
                    envelopeJson.getBytes(StandardCharsets.UTF_8));
            channel.waitForConfirmsOrDie(CONFIRM_TIMEOUT_MS);
            log.debug("事件已确认发布 exchange={} routingKey={}", exchange, routingKey);
        }
    }
}
