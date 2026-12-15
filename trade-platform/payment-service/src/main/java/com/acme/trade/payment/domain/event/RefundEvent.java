package com.acme.trade.payment.domain.event;

import com.acme.trade.shared.event.TradeEvent;

/**
 * 退款事件公共契约。
 */
public interface RefundEvent extends TradeEvent {

    String refundNo();

    String paymentNo();

    String orderNo();

    String appId();

    String tenantId();

    @Override
    default String aggregateType() {
        return "REFUND";
    }

    @Override
    default String aggregateId() {
        return refundNo();
    }
}
