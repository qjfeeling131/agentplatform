package com.acme.trade.event.consume;

/**
 * 乱序旧版本事件被 inbox 版本闸门拒绝（EVT-011）。
 *
 * <p>当同一 {@code (consumer_name, aggregate_id)} 已存在更高 aggregate_version 的
 * PROCESSED 事件时，后到的低版本消息在业务 Handler 执行<b>之前</b>被本异常中断，
 * 因此绝不会用旧状态覆盖新状态。</p>
 *
 * <p>本类刻意继承 {@link RuntimeException}：复用 {@link EventConsumptionTemplate}
 * 既有的「T1 回滚 inbox PROCESSING → T2 写 inbox FAILED / event_retry 退避 →
 * 达 maxAttempts 写 event_dead_letter」通道，不新增状态值、不新增表列。
 * 错误信息必须包含稳定检索标记 {@code OUT_OF_ORDER_VERSION}，供运维与 e2e 取证。</p>
 */
public class OutOfOrderVersionException extends RuntimeException {

    /** 稳定标记，写入 inbox_event.error_message / event_retry.last_error / event_dead_letter.failure_reason。 */
    public static final String MARKER = "OUT_OF_ORDER_VERSION";

    public OutOfOrderVersionException(String message) {
        super(message);
    }
}
