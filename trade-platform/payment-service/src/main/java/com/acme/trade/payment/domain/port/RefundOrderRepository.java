package com.acme.trade.payment.domain.port;

import com.acme.trade.payment.domain.model.RefundOrder;
import com.acme.trade.payment.domain.model.RefundStatus;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

/**
 * 退款单仓储端口。
 */
public interface RefundOrderRepository {

    /**
     * 退款单后台列表查询条件。appId/tenantId 由上下文强制注入；
     * 单号类为大小写不敏感模糊匹配；status 为精确匹配；时间过滤 requested_at。
     */
    record RefundSearchFilter(String appId,
                              String tenantId,
                              String refundNo,
                              String paymentNo,
                              String orderNo,
                              RefundStatus status,
                              Instant from,
                              Instant to) {
    }

    void insert(RefundOrder refundOrder);

    void update(RefundOrder refundOrder);

    Optional<RefundOrder> findByRefundNo(String refundNo);

    Optional<RefundOrder> findByRefundNo(String appId, String tenantId, String refundNo);

    List<RefundOrder> listByPaymentNo(String paymentNo);

    /**
     * 后台分页查询退款单，排序为 requested_at DESC, refund_no DESC。
     */
    List<RefundOrder> search(RefundSearchFilter filter, int limit, long offset);

    /**
     * 后台分页查询总数，条件与 {@link #search} 完全一致。
     */
    long countSearch(RefundSearchFilter filter);

    /**
     * 查询长时间未收敛的非终态退款单（PROCESSING/CREATED，且 updated_at 早于 cutoff），
     * 按 updated_at 升序，供主动查单补偿扫描。
     *
     * <p>default 空实现以兼容纯内存测试仓储；JDBC 生产实现覆盖本方法。</p>
     */
    default List<RefundOrder> listStuckBefore(Instant cutoff, int limit) {
        return List.of();
    }

    /**
     * 累加退款单连续查单未决次数并刷新 last_recovery_at，返回最新次数。
     * 退款单不存在时返回 0。default 空实现以兼容纯内存测试仓储。
     */
    default int incrementRecoveryAttempts(String refundNo, Instant now) {
        return 0;
    }
}
