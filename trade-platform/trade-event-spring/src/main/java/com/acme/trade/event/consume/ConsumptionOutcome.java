package com.acme.trade.event.consume;

/**
 * 一次消费边界处理的结果，供 Listener/HTTP 层决定 ACK/状态码。
 */
public enum ConsumptionOutcome {

    /** 首次消费且业务与 inbox PROCESSED 已提交。 */
    PROCESSED,

    /** (consumer,eventId) 已 PROCESSED，重复投递，直接 ACK。 */
    DUPLICATE,

    /** 业务异常已回滚，失败台账与指数退避 event_retry 已在独立事务落库，原消息可 ACK。 */
    RETRY_SCHEDULED,

    /** 失败次数达到上限，已写 event_dead_letter，原消息可 ACK（毒消息另走 broker DLQ）。 */
    DEAD_LETTERED
}
