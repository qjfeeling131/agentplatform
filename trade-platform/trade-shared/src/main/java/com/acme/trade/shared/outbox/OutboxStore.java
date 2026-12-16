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

    /**
     * 查询已进入死信（DEAD）的事件，供人工排查。
     */
    List<OutboxMessage> fetchDeadLetters(int limit);

    /**
     * 人工重投死信事件：重置为 PENDING、清零重试计数并立即调度。
     *
     * @return 是否成功重投（事件不存在或不是 DEAD 状态时返回 false）
     */
    boolean requeueDeadLetter(String eventId, Instant now);
}
