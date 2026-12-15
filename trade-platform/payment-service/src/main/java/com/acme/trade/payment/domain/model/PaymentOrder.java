package com.acme.trade.payment.domain.model;

import com.acme.trade.payment.domain.event.PaymentClosedEvent;
import com.acme.trade.payment.domain.event.PaymentCreatedEvent;
import com.acme.trade.payment.domain.event.PaymentFailedEvent;
import com.acme.trade.payment.domain.event.PaymentSucceededEvent;
import com.acme.trade.shared.error.BusinessException;
import com.acme.trade.shared.error.TradeErrorCode;
import com.acme.trade.shared.event.TradeEvent;
import com.acme.trade.shared.money.Money;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * 支付单聚合根。
 *
 * <p>支付成功必须以经过验签的渠道结果为准；超时只进入 UNKNOWN，不判定为失败。</p>
 */
public final class PaymentOrder {

    private static final String OPERATOR_SYSTEM = "SYSTEM";

    private final String paymentNo;
    private final String orderNo;
    private final String appId;
    private final String tenantId;
    private final String merchantId;
    private final String channelCode;
    private final String paymentMethod;
    private final Money amount;
    private final ClientContext clientContext;
    private final Instant createdAt;
    private final long version;

    private Money refundedAmount;
    private PaymentStatus status;
    private Instant paidAt;
    private String failReason;
    private Instant updatedAt;

    private final List<PaymentStatusEntry> pendingHistory = new ArrayList<>();
    private final List<TradeEvent> pendingEvents = new ArrayList<>();

    private PaymentOrder(PersistedState state) {
        this.paymentNo = state.paymentNo();
        this.orderNo = state.orderNo();
        this.appId = state.appId();
        this.tenantId = state.tenantId();
        this.merchantId = state.merchantId();
        this.channelCode = state.channelCode();
        this.paymentMethod = state.paymentMethod();
        this.amount = state.amount();
        this.clientContext = state.clientContext();
        this.status = state.status();
        this.refundedAmount = state.refundedAmount();
        this.paidAt = state.paidAt();
        this.failReason = state.failReason();
        this.createdAt = state.createdAt();
        this.updatedAt = state.updatedAt();
        this.version = state.version();
    }

    public static PaymentOrder create(CreatePaymentSpec spec, Instant now, String eventId) {
        Objects.requireNonNull(spec, "spec 不能为空");
        requireEventId(eventId);
        if (!spec.amount().isPositive()) {
            throw new BusinessException(TradeErrorCode.VALIDATION_ERROR, "支付金额必须大于 0");
        }
        PaymentOrder order = new PaymentOrder(new PersistedState(
                spec.paymentNo(), spec.orderNo(), spec.appId(), spec.tenantId(), spec.merchantId(),
                spec.channelCode(), spec.paymentMethod(), spec.amount(), spec.clientContext(),
                PaymentStatus.CREATED, Money.zero(spec.amount().currency()), null, null, now, now, 0L));
        order.pendingHistory.add(new PaymentStatusEntry(
                spec.paymentNo(), "NONE", PaymentStatus.CREATED.name(), "创建支付单", "API_CLIENT", now));
        order.pendingEvents.add(new PaymentCreatedEvent(eventId, now, spec.paymentNo(), spec.orderNo(),
                spec.appId(), spec.tenantId(), spec.amount().currency(), spec.amount().amount(), spec.merchantId()));
        return order;
    }

    public static PaymentOrder rehydrate(PersistedState state) {
        Objects.requireNonNull(state, "state 不能为空");
        return new PaymentOrder(state);
    }

    public void markPaying(Instant now) {
        Objects.requireNonNull(now, "now 不能为空");
        if (status == PaymentStatus.PAYING) {
            return;
        }
        transitionTo(PaymentStatus.PAYING, "发起支付", OPERATOR_SYSTEM, now);
    }

    /**
     * 渠道确认支付成功。
     */
    public void succeed(Money paidAmount, Instant paidAt, Instant now, String eventId) {
        Objects.requireNonNull(paidAmount, "paidAmount 不能为空");
        Objects.requireNonNull(paidAt, "paidAt 不能为空");
        requireEventId(eventId);

        if (status == PaymentStatus.SUCCEEDED) {
            if (amount.isSameAmount(paidAmount)) {
                return;
            }
            throw new BusinessException(TradeErrorCode.PAYMENT_STATE_CONFLICT,
                    "支付单 %s 已成功，金额 %d 与本次回调 %d 不一致"
                            .formatted(paymentNo, amount.amount(), paidAmount.amount()));
        }
        if (status == PaymentStatus.CLOSED) {
            throw new BusinessException(TradeErrorCode.PAYMENT_STATE_CONFLICT,
                    "支付单 %s 已关闭，不允许再置为成功".formatted(paymentNo));
        }
        if (!amount.isSameAmount(paidAmount)) {
            throw new BusinessException(TradeErrorCode.PAYMENT_AMOUNT_MISMATCH,
                    "回调金额 %d 与支付单金额 %d 不一致".formatted(paidAmount.amount(), amount.amount()));
        }

        this.paidAt = paidAt;
        this.failReason = null;
        transitionTo(PaymentStatus.SUCCEEDED, "渠道支付成功", OPERATOR_SYSTEM, now);
        pendingEvents.add(new PaymentSucceededEvent(eventId, now, paymentNo, orderNo, appId, tenantId,
                amount.currency(), amount.amount(), paidAt));
    }

    public void fail(String reason, Instant now, String eventId) {
        requireEventId(eventId);
        if (status == PaymentStatus.SUCCEEDED) {
            return;
        }
        if (status == PaymentStatus.CLOSED) {
            throw new BusinessException(TradeErrorCode.PAYMENT_STATE_CONFLICT,
                    "支付单 %s 已关闭，不允许置为失败".formatted(paymentNo));
        }
        this.failReason = reason;
        transitionTo(PaymentStatus.FAILED, "支付失败: " + reason, OPERATOR_SYSTEM, now);
        pendingEvents.add(new PaymentFailedEvent(eventId, now, paymentNo, orderNo, appId, tenantId, reason));
    }

    /**
     * 支付结果未知（请求超时等），必须通过主动查询或对账确认，不能当作失败。
     */
    public void markUnknown(String reason, Instant now) {
        if (status == PaymentStatus.SUCCEEDED || status == PaymentStatus.CLOSED) {
            return;
        }
        this.failReason = reason;
        transitionTo(PaymentStatus.UNKNOWN, "支付结果未知: " + reason, OPERATOR_SYSTEM, now);
    }

    public void close(String reason, Instant now, String eventId) {
        requireEventId(eventId);
        if (status == PaymentStatus.CLOSED) {
            return;
        }
        if (status == PaymentStatus.SUCCEEDED) {
            throw new BusinessException(TradeErrorCode.PAYMENT_STATE_CONFLICT,
                    "支付单 %s 已支付成功，不能关闭".formatted(paymentNo));
        }
        transitionTo(PaymentStatus.CLOSED, "关闭支付单: " + reason, OPERATOR_SYSTEM, now);
        pendingEvents.add(new PaymentClosedEvent(eventId, now, paymentNo, orderNo, appId, tenantId, reason));
    }

    /**
     * 退款成功后累计已退金额，累计值不允许超过支付金额。
     */
    public void markRefunded(Money refundAmount, Instant now) {
        Objects.requireNonNull(refundAmount, "refundAmount 不能为空");
        if (status != PaymentStatus.SUCCEEDED) {
            throw new BusinessException(TradeErrorCode.REFUND_STATE_CONFLICT,
                    "支付单 %s 当前状态 %s 不允许退款".formatted(paymentNo, status));
        }
        Money next = refundedAmount.plus(refundAmount);
        if (next.isGreaterThan(amount)) {
            throw new BusinessException(TradeErrorCode.REFUND_AMOUNT_EXCEEDED,
                    "累计退款 %d 超过支付金额 %d".formatted(next.amount(), amount.amount()));
        }
        this.refundedAmount = next;
        this.updatedAt = now;
    }

    public Money refundableAmount() {
        if (status != PaymentStatus.SUCCEEDED) {
            return Money.zero(amount.currency());
        }
        return amount.minus(refundedAmount);
    }

    private void transitionTo(PaymentStatus target, String reason, String operator, Instant now) {
        if (!status.canTransitionTo(target)) {
            throw new BusinessException(TradeErrorCode.PAYMENT_STATE_CONFLICT,
                    "支付单 %s 状态不允许从 %s 变更为 %s".formatted(paymentNo, status, target));
        }
        PaymentStatus from = status;
        this.status = target;
        this.updatedAt = now;
        this.pendingHistory.add(new PaymentStatusEntry(paymentNo, from.name(), target.name(), reason, operator, now));
    }

    private static void requireEventId(String eventId) {
        if (eventId == null || eventId.isBlank()) {
            throw new IllegalArgumentException("eventId 不能为空");
        }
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

    public String paymentMethod() {
        return paymentMethod;
    }

    public Money amount() {
        return amount;
    }

    public Money refundedAmount() {
        return refundedAmount;
    }

    public ClientContext clientContext() {
        return clientContext;
    }

    public PaymentStatus status() {
        return status;
    }

    public Instant paidAt() {
        return paidAt;
    }

    public String failReason() {
        return failReason;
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

    public List<PaymentStatusEntry> pendingHistory() {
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
            String paymentNo,
            String orderNo,
            String appId,
            String tenantId,
            String merchantId,
            String channelCode,
            String paymentMethod,
            Money amount,
            ClientContext clientContext,
            PaymentStatus status,
            Money refundedAmount,
            Instant paidAt,
            String failReason,
            Instant createdAt,
            Instant updatedAt,
            long version) {

        public PersistedState {
            Objects.requireNonNull(paymentNo, "paymentNo 不能为空");
            Objects.requireNonNull(amount, "amount 不能为空");
            Objects.requireNonNull(status, "status 不能为空");
            Objects.requireNonNull(createdAt, "createdAt 不能为空");
            clientContext = clientContext == null ? ClientContext.empty() : clientContext;
            refundedAmount = refundedAmount == null ? Money.zero(amount.currency()) : refundedAmount;
        }
    }
}
