package com.acme.trade.order.domain.event;

import java.time.Instant;

/**
 * 订单补偿请求事件（order.compensation.requested）。
 *
 * <p>安全网事件：已取消/关闭的订单又收到支付成功（竞争时序），订单侧不放宽状态机，
 * 而是同事务追加本事件，请求支付中心对该笔支付执行自动全额退款补偿。</p>
 *
 * @param paymentNo 竞争成功的支付单号（支付中心据此定位并幂等退款）
 * @param amount    支付金额（分）
 * @param currency  币种
 * @param reason    补偿原因
 */
public record OrderCompensationRequestedEvent(
        String eventId,
        Instant occurredAt,
        String orderNo,
        String appId,
        String tenantId,
        String paymentNo,
        long amount,
        String currency,
        String reason) implements OrderEvent {

    @Override
    public String eventType() {
        return "order.compensation.requested";
    }
}
