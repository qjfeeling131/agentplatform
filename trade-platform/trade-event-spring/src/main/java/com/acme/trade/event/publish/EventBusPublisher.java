package com.acme.trade.event.publish;

/**
 * 事件发布端口：把完整 Envelope JSON 发布到指定 Exchange/RoutingKey。
 * RabbitMQ 模式由 trade-event-spring 提供同步 confirm 实现；HTTP 模式由各服务旧通道承担。
 */
@FunctionalInterface
public interface EventBusPublisher {

    void publish(String exchange, String routingKey, String envelopeJson) throws Exception;
}
