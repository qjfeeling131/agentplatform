package com.acme.trade.shared.outbox;

/**
 * 领域事件序列化端口，实现位于基础设施层（Jackson）。
 */
public interface DomainEventSerializer {

    String serialize(Object event);

    <T> T deserialize(String payload, Class<T> type);
}
