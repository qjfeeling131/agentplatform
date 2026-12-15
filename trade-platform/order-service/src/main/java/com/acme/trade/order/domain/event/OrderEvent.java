package com.acme.trade.order.domain.event;

import com.acme.trade.shared.event.TradeEvent;

/**
 * 订单事件公共契约：聚合信息由订单号承载。
 */
public interface OrderEvent extends TradeEvent {

    String orderNo();

    String appId();

    String tenantId();

    @Override
    default String aggregateType() {
        return "ORDER";
    }

    @Override
    default String aggregateId() {
        return orderNo();
    }
}
