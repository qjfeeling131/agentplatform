package com.acme.trade.payment.domain.model;

import com.acme.trade.shared.error.BusinessException;
import com.acme.trade.shared.error.TradeErrorCode;

import java.time.Instant;
import java.util.Objects;

/**
 * 支付尝试：一次支付单可以有多条尝试，记录渠道交互明细用于排障与对账。
 */
public final class PaymentAttempt {

    private final String attemptNo;
    private final String paymentNo;
    private final String channelCode;
    private final String merchantId;
    private final Instant requestedAt;
    private final long version;

    private PaymentAttemptStatus status;
    private String channelTradeNo;
    private String credentialPayload;
    private String errorCode;
    private String errorMessage;
    private Instant finishedAt;

    private PaymentAttempt(PersistedState state) {
        this.attemptNo = state.attemptNo();
        this.paymentNo = state.paymentNo();
        this.channelCode = state.channelCode();
        this.merchantId = state.merchantId();
        this.status = state.status();
        this.channelTradeNo = state.channelTradeNo();
        this.credentialPayload = state.credentialPayload();
        this.errorCode = state.errorCode();
        this.errorMessage = state.errorMessage();
        this.requestedAt = state.requestedAt();
        this.finishedAt = state.finishedAt();
        this.version = state.version();
    }

    public static PaymentAttempt create(String attemptNo, String paymentNo, String channelCode,
                                        String merchantId, Instant now) {
        Objects.requireNonNull(attemptNo, "attemptNo 不能为空");
        return new PaymentAttempt(new PersistedState(attemptNo, paymentNo, channelCode, merchantId,
                PaymentAttemptStatus.CREATED, null, null, null, null, now, null, 0L));
    }

    public static PaymentAttempt rehydrate(PersistedState state) {
        return new PaymentAttempt(state);
    }

    public void markSuccess(String channelTradeNo, String credentialPayload, Instant now) {
        this.channelTradeNo = channelTradeNo;
        this.credentialPayload = credentialPayload;
        transitionTo(PaymentAttemptStatus.SUCCEEDED, now);
    }

    public void markFailed(String errorCode, String errorMessage, Instant now) {
        this.errorCode = errorCode;
        this.errorMessage = errorMessage;
        transitionTo(PaymentAttemptStatus.FAILED, now);
    }

    public void markUnknown(String errorMessage, Instant now) {
        this.errorMessage = errorMessage;
        transitionTo(PaymentAttemptStatus.UNKNOWN, now);
    }

    public void markPaying() {
        if (status == PaymentAttemptStatus.CREATED) {
            this.status = PaymentAttemptStatus.PAYING;
        }
    }

    private void transitionTo(PaymentAttemptStatus target, Instant now) {
        if (!status.canTransitionTo(target)) {
            throw new BusinessException(TradeErrorCode.PAYMENT_STATE_CONFLICT,
                    "支付尝试 %s 状态不允许从 %s 变更为 %s".formatted(attemptNo, status, target));
        }
        this.status = target;
        this.finishedAt = now;
    }

    public String attemptNo() {
        return attemptNo;
    }

    public String paymentNo() {
        return paymentNo;
    }

    public String channelCode() {
        return channelCode;
    }

    public String merchantId() {
        return merchantId;
    }

    public PaymentAttemptStatus status() {
        return status;
    }

    public String channelTradeNo() {
        return channelTradeNo;
    }

    public String credentialPayload() {
        return credentialPayload;
    }

    public String errorCode() {
        return errorCode;
    }

    public String errorMessage() {
        return errorMessage;
    }

    public Instant requestedAt() {
        return requestedAt;
    }

    public Instant finishedAt() {
        return finishedAt;
    }

    public long version() {
        return version;
    }

    public record PersistedState(
            String attemptNo,
            String paymentNo,
            String channelCode,
            String merchantId,
            PaymentAttemptStatus status,
            String channelTradeNo,
            String credentialPayload,
            String errorCode,
            String errorMessage,
            Instant requestedAt,
            Instant finishedAt,
            long version) {

        public PersistedState {
            Objects.requireNonNull(attemptNo, "attemptNo 不能为空");
            Objects.requireNonNull(paymentNo, "paymentNo 不能为空");
            Objects.requireNonNull(status, "status 不能为空");
            Objects.requireNonNull(requestedAt, "requestedAt 不能为空");
        }
    }
}
