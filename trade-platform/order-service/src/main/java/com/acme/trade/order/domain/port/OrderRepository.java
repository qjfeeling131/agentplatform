package com.acme.trade.order.domain.port;

import com.acme.trade.order.domain.model.OrderStatus;
import com.acme.trade.order.domain.model.TradeOrder;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

/**
 * 订单仓储端口。实现位于基础设施层，领域层只依赖该接口。
 */
public interface OrderRepository {

    /**
     * 订单后台列表查询条件。appId/tenantId 由上下文强制注入，其余为可选筛选。
     * 单号类为大小写不敏感模糊匹配；status/externalUserId 为精确匹配；时间过滤 created_at。
     */
    record OrderSearchFilter(String appId,
                             String tenantId,
                             String orderNo,
                             String bizOrderNo,
                             OrderStatus status,
                             String externalUserId,
                             Instant from,
                             Instant to) {
    }


    /**
     * 新增订单（含明细、金额快照、初始状态历史）。
     */
    void insert(TradeOrder order);

    /**
     * 按乐观锁更新订单状态与金额，并追加状态历史。
     *
     * @throws com.acme.trade.shared.error.SystemException 版本冲突
     */
    void update(TradeOrder order);

    Optional<TradeOrder> findByOrderNo(String orderNo);

    Optional<TradeOrder> findByOrderNo(String appId, String tenantId, String orderNo);

    Optional<TradeOrder> findByBizOrderNo(String appId, String tenantId, String bizOrderNo);

    /**
     * 查询已超时但仍处于 CREATED 的订单，供关闭任务使用。
     */
    List<TradeOrder> findExpired(Instant now, int limit);

    /**
     * 后台分页查询订单，排序为 created_at DESC, order_no DESC。
     */
    List<TradeOrder> search(OrderSearchFilter filter, int limit, long offset);

    /**
     * 后台分页查询总数，条件与 {@link #search} 完全一致。
     */
    long countSearch(OrderSearchFilter filter);
}
