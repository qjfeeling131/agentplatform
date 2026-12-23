package com.acme.trade.shared.outbox;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

/**
 * Outbox 存储端口，由各服务的数据库适配器实现。
 *
 * <p>V1.1 新增抢占（claim）、僵死锁回收、发布完成标记与按 eventId 查询能力；
 * 全部以 default 方法提供回退实现（委托 V1 的拉取/标记方法），
 * 使未升级的服务（如 product-service）与既有内存测试假件保持源码/二进制兼容。</p>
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

    // ==================== V1.1 可靠投递扩展（default 回退，避免破坏既有实现） ====================

    /**
     * 抢占一批可投递事件：将符合条件的 PENDING 行以 locked_by/locked_at 占位并返回。
     *
     * <p>升级实现应使用 {@code FOR UPDATE SKIP LOCKED}（PostgreSQL）或可移植的
     * 「UPDATE ... WHERE id IN (SELECT ...)」（H2）策略，并在顺序闸门开启时保证
     * 同一 aggregate 的前序版本未完成则不返回后续版本。</p>
     *
     * @param owner             抢占者标识（实例/线程名），写入 locked_by
     * @param limit             单批上限
     * @param now               当前时间
     * @param lockStaleSeconds  僵死锁判定秒数；持有 PROCESSING 锁超过该时长的行可被重新抢占
     * @param orderingGate      是否开启同聚合顺序闸门
     * @return 本抢占者获得的事件（已处于被锁定/处理中语义）
     */
    default List<OutboxMessage> claimPending(String owner, int limit, Instant now,
                                            int lockStaleSeconds, boolean orderingGate) {
        return fetchDispatchable(limit, now);
    }

    /**
     * 回收僵死的 PROCESSING 锁：把 locked_at 早于 {@code now - lockStaleSeconds} 的事件
     * 重置为可被再次抢占的 PENDING 状态。
     *
     * @return 回收的行数
     */
    default int reclaimStaleLocks(String owner, int lockStaleSeconds, Instant now) {
        return 0;
    }

    /**
     * 事件已成功发布到 MQ/传输层：标记完成并记录 published_at。
     * 回退实现委托 {@link #markDispatched(String, Instant)}。
     */
    default void markPublished(String eventId, Instant publishedAt) {
        markDispatched(eventId, publishedAt);
    }

    /**
     * 按全局 eventId 查询 Outbox 行（EventOps 链路视图使用）；未升级实现返回空。
     */
    default Optional<OutboxMessage> findByEventId(String eventId) {
        return Optional.empty();
    }
}
