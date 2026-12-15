package com.acme.trade.order.domain.event;

import java.time.Instant;

/**
 * 订单关闭事件（order.closed），用于超时未支付或主动关闭。
 */
public record OrderClosedEvent(
        String eventId,
        Instant occurredAt,
        String orderNo,
        String appId,
        String tenantId,
        String reason) implements OrderEvent {

    @Override
    public String eventType() {
        return "order.closed";
    }
}
