package com.acme.trade.payment.domain.port;

import com.acme.trade.payment.domain.model.PaymentOrder;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

/**
 * 支付单仓储端口。
 */
public interface PaymentOrderRepository {

    void insert(PaymentOrder paymentOrder);

    void update(PaymentOrder paymentOrder);

    Optional<PaymentOrder> findByPaymentNo(String paymentNo);

    Optional<PaymentOrder> findByPaymentNo(String appId, String tenantId, String paymentNo);

    /**
     * 查询某订单下未关闭的支付单（首期同一订单仅允许一个有效支付单）。
     */
    List<PaymentOrder> findActiveByOrderNo(String appId, String tenantId, String orderNo);

    /**
     * 查询指定时间区间内支付成功的支付单，供对账使用。
     */
    List<PaymentOrder> listSucceededBetween(String appId, String tenantId, java.time.Instant from,
                                            java.time.Instant to, String channelCode);

    /**
     * 查询长时间停留在 PAYING/UNKNOWN 的支付单，供主动补偿核对（按更新先后升序，限量）。
     */
    List<PaymentOrder> listStuckBefore(Instant updatedBefore, int limit);

    /**
     * 查询指定账期内未成功且未关闭的支付单（UNKNOWN/PAYING/FAILED/CREATED），供对账差异分析。
     */
    List<PaymentOrder> listUnresolvedBetween(String appId, String tenantId, Instant from,
                                             Instant to, String channelCode);
}
