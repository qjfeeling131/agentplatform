package com.acme.trade.order.domain.model;

import com.acme.trade.order.domain.event.OrderCancelledEvent;
import com.acme.trade.order.domain.event.OrderClosedEvent;
import com.acme.trade.order.domain.event.OrderCreatedEvent;
import com.acme.trade.order.domain.event.OrderPaidEvent;
import com.acme.trade.order.domain.event.OrderRefundedEvent;
import com.acme.trade.shared.error.BusinessException;
import com.acme.trade.shared.error.TradeErrorCode;
import com.acme.trade.shared.event.TradeEvent;
import com.acme.trade.shared.money.Money;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * 公共交易订单聚合根。
 *
 * <p>纯领域对象：不依赖 Spring、数据库、消息队列与任何渠道 SDK。所有状态流转都必须经过本类方法，
 * 流转过程同时记录状态历史与领域事件，由应用层在同一事务内落库。</p>
 */
public final class TradeOrder {

    private static final String OPERATOR_PAYMENT_CENTER = "PAYMENT_CENTER";

    private final String orderNo;
    private final String appId;
    private final String tenantId;
    private final String bizType;
    private final String bizOrderNo;
    private final String externalUserId;
    private final String notifyUrl;
    private final List<OrderItem> items;
    private final Instant expireAt;
    private final Instant createdAt;
    private final long version;

    private OrderAmountSnapshot amount;
    private OrderStatus status;
    private Instant paidAt;
    private Instant updatedAt;

    private final List<OrderStatusEntry> pendingHistory = new ArrayList<>();
    private final List<TradeEvent> pendingEvents = new ArrayList<>();

    private TradeOrder(PersistedState state) {
        this.orderNo = state.orderNo();
        this.appId = state.appId();
        this.tenantId = state.tenantId();
        this.bizType = state.bizType();
        this.bizOrderNo = state.bizOrderNo();
        this.externalUserId = state.externalUserId();
        this.notifyUrl = state.notifyUrl();
        this.items = List.copyOf(state.items());
        this.amount = Objects.requireNonNull(state.amount(), "amount 不能为空");
        this.status = Objects.requireNonNull(state.status(), "status 不能为空");
        this.paidAt = state.paidAt();
        this.expireAt = state.expireAt();
        this.createdAt = state.createdAt();
        this.updatedAt = state.updatedAt();
        this.version = state.version();
    }

    /**
     * 创建新订单（状态 CREATED），并记录 order.created 事件。
     */
    public static TradeOrder create(CreateOrderSpec spec, Instant now, String eventId) {
        Objects.requireNonNull(spec, "spec 不能为空");
        Objects.requireNonNull(now, "now 不能为空");
        if (eventId == null || eventId.isBlank()) {
            throw new IllegalArgumentException("eventId 不能为空");
        }
        if (!spec.expireAt().isAfter(now)) {
            throw new BusinessException(TradeErrorCode.ORDER_EXPIRED, "订单过期时间必须晚于当前时间");
        }
        if (spec.items().isEmpty()) {
            throw new BusinessException(TradeErrorCode.ORDER_AMOUNT_INVALID, "订单至少需要一个明细项");
        }
        long itemsTotal = 0L;
        for (OrderItem item : spec.items()) {
            itemsTotal = Math.addExact(itemsTotal, item.totalAmount().amount());
        }
        if (itemsTotal != spec.totalAmount().amount()) {
            throw new BusinessException(TradeErrorCode.ORDER_AMOUNT_INVALID,
                    "明细金额合计 %d 与订单总额 %d 不一致".formatted(itemsTotal, spec.totalAmount().amount()));
        }
        if (!spec.payableAmount().isPositive()) {
            throw new BusinessException(TradeErrorCode.ORDER_AMOUNT_INVALID, "应付金额必须大于 0");
        }

        OrderAmountSnapshot amount =
                OrderAmountSnapshot.initial(spec.totalAmount(), spec.discountAmount(), spec.payableAmount());
        TradeOrder order = new TradeOrder(new PersistedState(
                spec.orderNo(), spec.appId(), spec.tenantId(), spec.bizType(), spec.bizOrderNo(),
                spec.externalUserId(), spec.notifyUrl(), spec.items(), amount, OrderStatus.CREATED,
                null, spec.expireAt(), now, now, 0L));
        order.pendingHistory.add(new OrderStatusEntry(
                spec.orderNo(), "NONE", OrderStatus.CREATED.name(), "订单创建", "API_CLIENT", now));
        order.pendingEvents.add(new OrderCreatedEvent(
                eventId, now, spec.orderNo(), spec.appId(), spec.tenantId(), spec.bizType(), spec.bizOrderNo(),
                amount.currency(), amount.totalAmount().amount(), amount.discountAmount().amount(),
                amount.payableAmount().amount(), spec.expireAt()));
        return order;
    }

    public static TradeOrder rehydrate(PersistedState state) {
        Objects.requireNonNull(state, "state 不能为空");
        return new TradeOrder(state);
    }

    // ==================== 状态流转 ====================

    /**
     * 支付发起：CREATED → PAYING。已处于 PAYING 视为幂等。
     */
    public void markPaying(Instant now) {
        Objects.requireNonNull(now, "now 不能为空");
        if (status == OrderStatus.PAYING) {
            return;
        }
        transitionTo(OrderStatus.PAYING, "支付发起", OPERATOR_PAYMENT_CENTER, now);
    }

    /**
     * 支付成功：CREATED/PAYING → PAID。
     *
     * <p>已取消或已关闭订单收到支付成功属于并发冲突，必须抛出异常进入人工仲裁，不能静默覆盖状态。</p>
     */
    public void applyPaymentSuccess(Money paid, Instant paidAt, Instant now, String eventId) {
        Objects.requireNonNull(paid, "paid 不能为空");
        Objects.requireNonNull(paidAt, "paidAt 不能为空");
        Objects.requireNonNull(now, "now 不能为空");
        requireEventId(eventId);

        if (status.isPaid()) {
            if (amount.paidAmount().isSameAmount(paid)) {
                return;
            }
            throw new BusinessException(TradeErrorCode.ORDER_STATE_CONFLICT,
                    "订单 %s 已支付金额 %d，收到不一致的支付成功金额 %d"
                            .formatted(orderNo, amount.paidAmount().amount(), paid.amount()));
        }
        if (status == OrderStatus.CANCELLED || status == OrderStatus.CLOSED) {
            throw new BusinessException(TradeErrorCode.ORDER_STATE_CONFLICT,
                    "订单 %s 当前状态 %s，收到支付成功通知，需人工仲裁".formatted(orderNo, status));
        }
        if (!amount.payableAmount().isSameAmount(paid)) {
            throw new BusinessException(TradeErrorCode.ORDER_AMOUNT_INVALID,
                    "支付金额 %d 与应付金额 %d 不一致".formatted(paid.amount(), amount.payableAmount().amount()));
        }

        this.amount = amount.withPaid(paid);
        this.paidAt = paidAt;
        transitionTo(OrderStatus.PAID, "支付成功", OPERATOR_PAYMENT_CENTER, now);
        pendingEvents.add(new OrderPaidEvent(eventId, now, orderNo, appId, tenantId, amount.currency(),
                amount.payableAmount().amount(), amount.paidAmount().amount(), paidAt));
    }

    /**
     * 退款处理中：PAID → REFUNDING。
     */
    public void beginRefund(Instant now) {
        Objects.requireNonNull(now, "now 不能为空");
        if (status == OrderStatus.REFUNDING) {
            return;
        }
        transitionTo(OrderStatus.REFUNDING, "退款处理中", OPERATOR_PAYMENT_CENTER, now);
    }

    /**
     * 退款成功入账：累计退款金额不允许超过已支付金额。
     */
    public void applyRefund(Money refundAmount, Instant now, String eventId) {
        Objects.requireNonNull(refundAmount, "refundAmount 不能为空");
        Objects.requireNonNull(now, "now 不能为空");
        requireEventId(eventId);

        if (!status.isPaid()) {
            throw new BusinessException(TradeErrorCode.ORDER_STATE_CONFLICT,
                    "订单 %s 当前状态 %s 不允许退款入账".formatted(orderNo, status));
        }
        if (!refundAmount.isPositive()) {
            throw new BusinessException(TradeErrorCode.REFUND_AMOUNT_EXCEEDED, "退款金额必须大于 0");
        }
        Money refundable = amount.refundableAmount();
        if (refundAmount.isGreaterThan(refundable)) {
            throw new BusinessException(TradeErrorCode.REFUND_AMOUNT_EXCEEDED,
                    "退款金额 %d 超过可退金额 %d".formatted(refundAmount.amount(), refundable.amount()));
        }

        this.amount = amount.withRefunded(amount.refundedAmount().plus(refundAmount));
        OrderStatus target = amount.refundedAmount().isSameAmount(amount.paidAmount())
                ? OrderStatus.REFUNDED
                : OrderStatus.PARTIALLY_REFUNDED;
        transitionTo(target, "退款成功", OPERATOR_PAYMENT_CENTER, now);
        pendingEvents.add(new OrderRefundedEvent(eventId, now, orderNo, appId, tenantId, amount.currency(),
                refundAmount.amount(), amount.refundedAmount().amount(), amount.paidAmount().amount(),
                status.name()));
    }

    /**
     * 取消订单：仅未支付订单可取消；已支付订单必须走退款流程。
     */
    public void cancel(String reason, String operator, Instant now, String eventId) {
        Objects.requireNonNull(now, "now 不能为空");
        requireEventId(eventId);
        if (status == OrderStatus.PAID || status == OrderStatus.PARTIALLY_REFUNDED
                || status == OrderStatus.REFUNDING || status == OrderStatus.REFUNDED) {
            throw new BusinessException(TradeErrorCode.ORDER_ALREADY_PAID,
                    "订单 %s 已支付，不能取消，请发起退款".formatted(orderNo));
        }
        if (status == OrderStatus.CANCELLED) {
            return;
        }
        transitionTo(OrderStatus.CANCELLED, requireReason(reason, "取消原因"), operator, now);
        pendingEvents.add(new OrderCancelledEvent(eventId, now, orderNo, appId, tenantId,
                requireReason(reason, "取消原因"), operator));
    }

    /**
     * 关闭订单：仅未支付且未发起支付的订单可关闭（超时关闭或业务主动关闭）。
     */
    public void close(String reason, Instant now, String eventId) {
        Objects.requireNonNull(now, "now 不能为空");
        requireEventId(eventId);
        if (status == OrderStatus.CLOSED) {
            return;
        }
        if (status != OrderStatus.CREATED) {
            throw new BusinessException(TradeErrorCode.ORDER_STATE_CONFLICT,
                    "订单 %s 当前状态 %s 不允许关闭".formatted(orderNo, status));
        }
        transitionTo(OrderStatus.CLOSED, requireReason(reason, "关闭原因"), "SYSTEM", now);
        pendingEvents.add(new OrderClosedEvent(eventId, now, orderNo, appId, tenantId, requireReason(reason, "关闭原因")));
    }

    public boolean isExpired(Instant now) {
        return expireAt != null && !expireAt.isAfter(now);
    }

    public boolean isPayable(Instant now) {
        return (status == OrderStatus.CREATED || status == OrderStatus.PAYING) && !isExpired(now);
    }

    private void transitionTo(OrderStatus target, String reason, String operator, Instant now) {
        if (!status.canTransitionTo(target)) {
            throw new BusinessException(TradeErrorCode.ORDER_STATE_CONFLICT,
                    "订单 %s 状态不允许从 %s 变更为 %s".formatted(orderNo, status, target));
        }
        OrderStatus from = status;
        this.status = target;
        this.updatedAt = now;
        this.pendingHistory.add(new OrderStatusEntry(orderNo, from.name(), target.name(), reason, operator, now));
    }

    private static void requireEventId(String eventId) {
        if (eventId == null || eventId.isBlank()) {
            throw new IllegalArgumentException("eventId 不能为空");
        }
    }

    private static String requireReason(String reason, String field) {
        if (reason == null || reason.isBlank()) {
            throw new BusinessException(TradeErrorCode.VALIDATION_ERROR, field + " 不能为空");
        }
        return reason;
    }

    // ==================== 查询 ====================

    public String orderNo() {
        return orderNo;
    }

    public String appId() {
        return appId;
    }

    public String tenantId() {
        return tenantId;
    }

    public String bizType() {
        return bizType;
    }

    public String bizOrderNo() {
        return bizOrderNo;
    }

    public String externalUserId() {
        return externalUserId;
    }

    public String notifyUrl() {
        return notifyUrl;
    }

    public List<OrderItem> items() {
        return items;
    }

    public OrderAmountSnapshot amount() {
        return amount;
    }

    public OrderStatus status() {
        return status;
    }

    public Instant paidAt() {
        return paidAt;
    }

    public Instant expireAt() {
        return expireAt;
    }

    public Instant createdAt() {
        return createdAt;
    }

    public Instant updatedAt() {
        return updatedAt;
    }

    public long version() {
        return version;
    }

    public List<OrderStatusEntry> pendingHistory() {
        return List.copyOf(pendingHistory);
    }

    public void clearPendingHistory() {
        pendingHistory.clear();
    }

    public List<TradeEvent> pendingEvents() {
        return List.copyOf(pendingEvents);
    }

    public List<TradeEvent> pullEvents() {
        List<TradeEvent> events = List.copyOf(pendingEvents);
        pendingEvents.clear();
        return events;
    }

    /**
     * 持久化快照，用于从数据库重建聚合。
     */
    public record PersistedState(
            String orderNo,
            String appId,
            String tenantId,
            String bizType,
            String bizOrderNo,
            String externalUserId,
            String notifyUrl,
            List<OrderItem> items,
            OrderAmountSnapshot amount,
            OrderStatus status,
            Instant paidAt,
            Instant expireAt,
            Instant createdAt,
            Instant updatedAt,
            long version) {

        public PersistedState {
            Objects.requireNonNull(orderNo, "orderNo 不能为空");
            Objects.requireNonNull(appId, "appId 不能为空");
            Objects.requireNonNull(tenantId, "tenantId 不能为空");
            items = List.copyOf(items);
            Objects.requireNonNull(status, "status 不能为空");
            Objects.requireNonNull(createdAt, "createdAt 不能为空");
        }
    }
}
