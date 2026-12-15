package com.acme.trade.payment.domain.port;

/**
 * 订单中心访问端口。支付中心不直接访问订单库，只通过该端口校验金额与订单状态。
 */
public interface OrderCenterPort {

    /**
     * @throws com.acme.trade.shared.error.BusinessException 订单不存在或无权限
     */
    OrderSnapshot fetchOrder(String appId, String tenantId, String orderNo);
}
