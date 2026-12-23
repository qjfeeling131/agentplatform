package com.acme.trade.event.consume;

import com.acme.trade.shared.event.EventEnvelope;

/**
 * 领域事件处理器（由各服务提供，适配既有 Application Service）。
 */
@FunctionalInterface
public interface DomainEventHandler {

    void handle(EventEnvelope envelope) throws Exception;
}
