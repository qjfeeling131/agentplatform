package com.acme.trade.shared.event;

import java.time.Instant;

/**
 * 事件消费记录端口，用于消费侧幂等（事件可能重复投递）。
 */
public interface EventConsumptionStore {

    /**
     * 原子地登记事件消费；若已消费过返回 false。
     */
    boolean markConsumedIfAbsent(String consumerName, String eventId, Instant consumedAt);
}
