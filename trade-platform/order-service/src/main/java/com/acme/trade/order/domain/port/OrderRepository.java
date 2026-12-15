package com.acme.trade.order.domain.port;

import com.acme.trade.order.domain.model.TradeOrder;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

/**
 * 订单仓储端口。实现位于基础设施层，领域层只依赖该接口。
 */
public interface OrderRepository {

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
}
