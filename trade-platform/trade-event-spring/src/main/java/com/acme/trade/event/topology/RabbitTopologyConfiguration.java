package com.acme.trade.event.topology;

import com.acme.trade.event.config.EventBusProperties;
import org.springframework.amqp.core.Binding;
import org.springframework.amqp.core.BindingBuilder;
import org.springframework.amqp.core.DirectExchange;
import org.springframework.amqp.core.Queue;
import org.springframework.amqp.core.QueueBuilder;
import org.springframework.amqp.core.TopicExchange;
import org.springframework.context.annotation.Bean;

import java.util.HashMap;
import java.util.Map;

/**
 * V1.1 RabbitMQ 拓扑（durable）：
 * 两个 Topic 业务交换机 + 一个 Direct 死信交换机；两条 quorum 业务队列及两条 classic DLQ；
 * 绑定关系见 {@link TradeTopology}。声明幂等，order/payment 两个服务均可安全重复声明。
 *
 * <p>队列类型可通过 {@code trade.events.queue.type=classic} 一键回退；
 * quorum 副本组大小本地为 1（{@code trade.events.queue.quorum-initial-group-size}），生产须为 3。</p>
 */
public class RabbitTopologyConfiguration {

    private final EventBusProperties properties;

    public RabbitTopologyConfiguration(EventBusProperties properties) {
        this.properties = properties;
    }

    @Bean
    public TopicExchange orderEventsExchange() {
        return new TopicExchange(TradeTopology.ORDER_EXCHANGE, true, false);
    }

    @Bean
    public TopicExchange paymentEventsExchange() {
        return new TopicExchange(TradeTopology.PAYMENT_EXCHANGE, true, false);
    }

    @Bean
    public DirectExchange tradeDlxExchange() {
        return new DirectExchange(TradeTopology.DLX_EXCHANGE, true, false);
    }

    @Bean
    public Queue orderPaymentEventsQueue() {
        return businessQueue(properties.getQueue().getOrderPaymentQueue(),
                TradeTopology.ORDER_PAYMENT_DLQ);
    }

    @Bean
    public Queue paymentOrderEventsQueue() {
        return businessQueue(properties.getQueue().getPaymentOrderQueue(),
                TradeTopology.PAYMENT_ORDER_DLQ);
    }

    @Bean
    public Queue orderPaymentEventsDlq() {
        return QueueBuilder.durable(TradeTopology.ORDER_PAYMENT_DLQ).build();
    }

    @Bean
    public Queue paymentOrderEventsDlq() {
        return QueueBuilder.durable(TradeTopology.PAYMENT_ORDER_DLQ).build();
    }

    @Bean
    public Binding bindOrderPaymentOnPaymentCreated() {
        return BindingBuilder.bind(orderPaymentEventsQueue())
                .to(paymentEventsExchange()).with(TradeTopology.PAYMENT_BINDING_PATTERN);
    }

    @Bean
    public Binding bindOrderPaymentOnRefund() {
        return BindingBuilder.bind(orderPaymentEventsQueue())
                .to(paymentEventsExchange()).with(TradeTopology.REFUND_BINDING_PATTERN);
    }

    @Bean
    public Binding bindPaymentOrderOnOrderEvents() {
        return BindingBuilder.bind(paymentOrderEventsQueue())
                .to(orderEventsExchange()).with(TradeTopology.ORDER_BINDING_PATTERN);
    }

    @Bean
    public Binding bindOrderPaymentDlq() {
        return BindingBuilder.bind(orderPaymentEventsDlq())
                .to(tradeDlxExchange()).with(TradeTopology.dlqRoutingKey(TradeTopology.ORDER_PAYMENT_QUEUE));
    }

    @Bean
    public Binding bindPaymentOrderDlq() {
        return BindingBuilder.bind(paymentOrderEventsDlq())
                .to(tradeDlxExchange()).with(TradeTopology.dlqRoutingKey(TradeTopology.PAYMENT_ORDER_QUEUE));
    }

    private Queue businessQueue(String name, String dlqName) {
        Map<String, Object> args = new HashMap<>();
        args.put("x-dead-letter-exchange", TradeTopology.DLX_EXCHANGE);
        args.put("x-dead-letter-routing-key", dlqName);
        if ("classic".equalsIgnoreCase(properties.getQueue().getType())) {
            args.put("x-queue-type", "classic");
        } else {
            args.put("x-queue-type", "quorum");
            args.put("x-quorum-initial-group-size",
                    properties.getQueue().getQuorumInitialGroupSize());
        }
        return QueueBuilder.durable(name).withArguments(args).build();
    }
}
