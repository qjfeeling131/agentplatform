package com.acme.trade.payment.domain.port;

import com.acme.trade.payment.domain.model.RefundOrder;

import java.util.List;
import java.util.Optional;

/**
 * 退款单仓储端口。
 */
public interface RefundOrderRepository {

    void insert(RefundOrder refundOrder);

    void update(RefundOrder refundOrder);

    Optional<RefundOrder> findByRefundNo(String refundNo);

    Optional<RefundOrder> findByRefundNo(String appId, String tenantId, String refundNo);

    List<RefundOrder> listByPaymentNo(String paymentNo);
}
