package com.acme.trade.shared.outbox;

import java.time.Instant;
import java.util.List;

/**
 * Outbox 存储端口，由各服务的数据库适配器实现。
 */
public interface OutboxStore {

    void append(OutboxMessage message);

    /**
     * 拉取待投递事件（按创建时间升序）。
     */
    List<OutboxMessage> fetchDispatchable(int limit, Instant now);

    void markDispatched(String eventId, Instant dispatchedAt);

    /**
     * 投递失败，按指数退避设置下次投递时间。
     */
    void markFailed(String eventId, Instant nextAttemptAt, String error);
}
