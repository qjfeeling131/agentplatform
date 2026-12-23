package com.acme.trade.order.domain.port;

import java.time.Instant;
import java.util.Optional;

/**
 * 订单竞争补偿状态端口（对应 order_trade.compensation_status / compensation_refund_no）。
 *
 * <p>补偿退款不改变订单主状态（CANCELLED/CLOSED 保持不变），仅记录补偿进展与退款单号，
 * 避免放宽订单状态机导致“已取消被支付覆盖”的一致性缺口。</p>
 */
public interface OrderCompensationRepository {

    /** 安全网触发：记录补偿请求已发出（compensation_status=REQUESTED）。 */
    void markRequested(String orderNo, Instant now);

    /** 补偿退款成功：compensation_status=REFUNDED 并登记退款单号（如 RFC-&lt;paymentNo&gt;）。 */
    void markRefunded(String orderNo, String refundNo, Instant now);

    /** 补偿失败/人工介入标记。 */
    void markFailed(String orderNo, String reason, Instant now);

    Optional<CompensationState> findByOrderNo(String orderNo);

    /**
     * @param status   NONE / REQUESTED / REFUNDED / FAILED
     * @param refundNo 补偿退款单号（可空）
     */
    record CompensationState(String orderNo, String status, String refundNo) {
    }
}
