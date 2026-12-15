package com.acme.trade.payment.domain.event;

import com.acme.trade.shared.event.TradeEvent;

/**
 * 支付事件公共契约。
 */
public interface PaymentEvent extends TradeEvent {

    String paymentNo();

    String orderNo();

    String appId();

    String tenantId();

    @Override
    default String aggregateType() {
        return "PAYMENT";
    }

    @Override
    default String aggregateId() {
        return paymentNo();
    }
}
