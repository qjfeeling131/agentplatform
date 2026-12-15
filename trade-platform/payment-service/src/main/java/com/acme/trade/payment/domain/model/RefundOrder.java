package com.acme.trade.payment.domain.model;

import com.acme.trade.payment.domain.event.RefundFailedEvent;
import com.acme.trade.payment.domain.event.RefundProcessingEvent;
import com.acme.trade.payment.domain.event.RefundSucceededEvent;
import com.acme.trade.shared.error.BusinessException;
import com.acme.trade.shared.error.TradeErrorCode;
import com.acme.trade.shared.event.TradeEvent;
import com.acme.trade.shared.money.Money;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * 退款单聚合根。支持全额与部分退款，累计金额由支付单负责校验。
 */
public final class RefundOrder {

    private static final String OPERATOR_SYSTEM = "SYSTEM";

    private final String refundNo;
    private final String paymentNo;
    private final String orderNo;
    private final String appId;
    private final String tenantId;
    private final String merchantId;
    private final String channelCode;
    private final Money refundAmount;
    private final String reason;
    private final Instant requestedAt;
    private final long version;

    private RefundStatus status;
    private String channelRefundNo;
    private String failReason;
    private Instant finishedAt;
    private Instant updatedAt;

    private final List<RefundStatusEntry> pendingHistory = new ArrayList<>();
    private final List<TradeEvent> pendingEvents = new ArrayList<>();

    private RefundOrder(PersistedState state) {
        this.refundNo = state.refundNo();
        this.paymentNo = state.paymentNo();
        this.orderNo = state.orderNo();
        this.appId = state.appId();
        this.tenantId = state.tenantId();
        this.merchantId = state.merchantId();
        this.channelCode = state.channelCode();
        this.refundAmount = state.refundAmount();
        this.reason = state.reason();
        this.status = state.status();
        this.channelRefundNo = state.channelRefundNo();
        this.failReason = state.failReason();
        this.requestedAt = state.requestedAt();
        this.finishedAt = state.finishedAt();
        this.updatedAt = state.updatedAt();
        this.version = state.version();
    }

    public static RefundOrder create(CreateRefundSpec spec, Instant now) {
        Objects.requireNonNull(spec, "spec 不能为空");
        if (!spec.refundAmount().isPositive()) {
            throw new BusinessException(TradeErrorCode.VALIDATION_ERROR, "退款金额必须大于 0");
        }
        RefundOrder refund = new RefundOrder(new PersistedState(
                spec.refundNo(), spec.paymentNo(), spec.orderNo(), spec.appId(), spec.tenantId(),
                spec.merchantId(), spec.channelCode(), spec.refundAmount(), spec.reason(),
                RefundStatus.CREATED, null, null, now, null, now, 0L));
        refund.pendingHistory.add(new RefundStatusEntry(
                spec.refundNo(), "NONE", RefundStatus.CREATED.name(), "创建退款单", "API_CLIENT", now));
        return refund;
    }

    public static RefundOrder rehydrate(PersistedState state) {
        return new RefundOrder(state);
    }

    /**
     * 进入退款处理中，并向订单中心发布 refund.processing。
     */
    public void markProcessing(Instant now, String eventId) {
        requireEventId(eventId);
        if (status == RefundStatus.PROCESSING) {
            return;
        }
        transitionTo(RefundStatus.PROCESSING, "退款处理中", OPERATOR_SYSTEM, now);
        pendingEvents.add(new RefundProcessingEvent(eventId, now, refundNo, paymentNo, orderNo, appId, tenantId,
                refundAmount.currency(), refundAmount.amount(), refundAmount.amount(), requestedAt));
    }

    public void succeed(String channelRefundNo, Money refundedTotalAmount, Instant now, String eventId) {
        requireEventId(eventId);
        if (status == RefundStatus.SUCCEEDED) {
            return;
        }
        this.channelRefundNo = channelRefundNo;
        this.failReason = null;
        transitionTo(RefundStatus.SUCCEEDED, "退款成功", OPERATOR_SYSTEM, now);
        pendingEvents.add(new RefundSucceededEvent(eventId, now, refundNo, paymentNo, orderNo, appId, tenantId,
                refundAmount.currency(), refundAmount.amount(), refundedTotalAmount.amount(), now));
    }

    public void fail(String reason, Instant now, String eventId) {
        requireEventId(eventId);
        if (status == RefundStatus.SUCCEEDED) {
            return;
        }
        this.failReason = reason;
        transitionTo(RefundStatus.FAILED, "退款失败: " + reason, OPERATOR_SYSTEM, now);
        pendingEvents.add(new RefundFailedEvent(eventId, now, refundNo, paymentNo, orderNo, appId, tenantId, reason));
    }

    public void close(String reason, Instant now) {
        transitionTo(RefundStatus.CLOSED, "关闭退款单: " + reason, OPERATOR_SYSTEM, now);
    }

    private void transitionTo(RefundStatus target, String reason, String operator, Instant now) {
        if (!status.canTransitionTo(target)) {
            throw new BusinessException(TradeErrorCode.REFUND_STATE_CONFLICT,
                    "退款单 %s 状态不允许从 %s 变更为 %s".formatted(refundNo, status, target));
        }
        RefundStatus from = status;
        this.status = target;
        this.updatedAt = now;
        if (target.isTerminal()) {
            this.finishedAt = now;
        }
        this.pendingHistory.add(new RefundStatusEntry(refundNo, from.name(), target.name(), reason, operator, now));
    }

    private static void requireEventId(String eventId) {
        if (eventId == null || eventId.isBlank()) {
            throw new IllegalArgumentException("eventId 不能为空");
        }
    }

    public String refundNo() {
        return refundNo;
    }

    public String paymentNo() {
        return paymentNo;
    }

    public String orderNo() {
        return orderNo;
    }

    public String appId() {
        return appId;
    }

    public String tenantId() {
        return tenantId;
    }

    public String merchantId() {
        return merchantId;
    }

    public String channelCode() {
        return channelCode;
    }

    public Money refundAmount() {
        return refundAmount;
    }

    public String reason() {
        return reason;
    }

    public RefundStatus status() {
        return status;
    }

    public String channelRefundNo() {
        return channelRefundNo;
    }

    public String failReason() {
        return failReason;
    }

    public Instant requestedAt() {
        return requestedAt;
    }

    public Instant finishedAt() {
        return finishedAt;
    }

    public Instant updatedAt() {
        return updatedAt;
    }

    public long version() {
        return version;
    }

    public List<RefundStatusEntry> pendingHistory() {
        return List.copyOf(pendingHistory);
    }

    public void clearPendingHistory() {
        pendingHistory.clear();
    }

    public List<TradeEvent> pullEvents() {
        List<TradeEvent> events = List.copyOf(pendingEvents);
        pendingEvents.clear();
        return events;
    }

    public record PersistedState(
            String refundNo,
            String paymentNo,
            String orderNo,
            String appId,
            String tenantId,
            String merchantId,
            String channelCode,
            Money refundAmount,
            String reason,
            RefundStatus status,
            String channelRefundNo,
            String failReason,
            Instant requestedAt,
            Instant finishedAt,
            Instant updatedAt,
            long version) {

        public PersistedState {
            Objects.requireNonNull(refundNo, "refundNo 不能为空");
            Objects.requireNonNull(refundAmount, "refundAmount 不能为空");
            Objects.requireNonNull(status, "status 不能为空");
            Objects.requireNonNull(requestedAt, "requestedAt 不能为空");
        }
    }
}
