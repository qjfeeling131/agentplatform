package com.acme.trade.order.domain.port;

import com.acme.trade.order.domain.model.OrderRefundRecord;

import java.util.List;

/**
 * 订单侧退款投影仓储端口。
 */
public interface OrderRefundViewRepository {

    void upsert(OrderRefundRecord record);

    List<OrderRefundRecord> findByOrderNo(String appId, String tenantId, String orderNo);
}
