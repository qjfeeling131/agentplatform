package com.acme.trade.payment.domain.port;

import com.acme.trade.payment.domain.model.PaymentOrder;
import com.acme.trade.payment.domain.model.PaymentStatus;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

/**
 * 支付单仓储端口。
 */
public interface PaymentOrderRepository {

    /**
     * 支付单后台列表查询条件。appId/tenantId 由上下文强制注入；
     * 单号类为大小写不敏感模糊匹配；channelCode/status 为精确匹配；时间过滤 created_at。
     */
    record PaymentSearchFilter(String appId,
                               String tenantId,
                               String paymentNo,
                               String orderNo,
                               String channelCode,
                               PaymentStatus status,
                               Instant from,
                               Instant to) {
    }


    void insert(PaymentOrder paymentOrder);

    void update(PaymentOrder paymentOrder);

    Optional<PaymentOrder> findByPaymentNo(String paymentNo);

    Optional<PaymentOrder> findByPaymentNo(String appId, String tenantId, String paymentNo);

    /**
     * 以行锁读取支付单（SELECT ... FOR UPDATE），用于退款等需要串行化额度校验的写用例。
     *
     * <p>必须在事务内调用；锁在事务提交/回滚时释放。</p>
     */
    Optional<PaymentOrder> lockByPaymentNo(String appId, String tenantId, String paymentNo);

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

    /**
     * 后台分页查询支付单，排序为 created_at DESC, payment_no DESC。
     */
    List<PaymentOrder> search(PaymentSearchFilter filter, int limit, long offset);

    /**
     * 后台分页查询总数，条件与 {@link #search} 完全一致。
     */
    long countSearch(PaymentSearchFilter filter);

    /**
     * 运维：主动查单恢复轮次快照（PAYING/UNKNOWN 支付单及其连续查单计数）。
     */
    record RecoverySnapshot(String paymentNo,
                            String orderNo,
                            String appId,
                            String tenantId,
                            String status,
                            int recoveryAttempts,
                            Instant lastRecoveryAt,
                            Instant updatedAt) {
    }

    /**
     * 运维：累加一次主动查单轮次并返回最新计数；内存假件可使用默认空实现。
     */
    default int incrementRecoveryAttempts(String paymentNo, Instant now) {
        return 0;
    }

    /**
     * 运维：列出仍处于 PAYING/UNKNOWN 的支付单恢复快照，按更新时间升序。
     */
    default List<RecoverySnapshot> listRecoverySnapshots(int limit) {
        return List.of();
    }
}
