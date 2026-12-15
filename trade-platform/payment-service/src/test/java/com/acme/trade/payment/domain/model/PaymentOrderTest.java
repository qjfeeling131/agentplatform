package com.acme.trade.payment.domain.model;

import com.acme.trade.shared.error.BusinessException;
import com.acme.trade.shared.error.TradeErrorCode;
import com.acme.trade.shared.money.Money;
import org.junit.jupiter.api.Test;

import java.time.Instant;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * 支付单状态机与金额约束测试。
 */
class PaymentOrderTest {

    private static final Instant NOW = Instant.parse("2026-01-01T00:00:00Z");

    @Test
    void timeoutShouldBecomeUnknownInsteadOfFailed() {
        PaymentOrder payment = newPayment();
        payment.markPaying(NOW);
        payment.markUnknown("渠道超时", NOW);

        assertThat(payment.status()).isEqualTo(PaymentStatus.UNKNOWN);
        assertThat(payment.status()).isNotEqualTo(PaymentStatus.FAILED);
    }

    @Test
    void lateSuccessAfterUnknownShouldBeAccepted() {
        PaymentOrder payment = newPayment();
        payment.markPaying(NOW);
        payment.markUnknown("渠道超时", NOW);
        payment.succeed(Money.of(10_000, "CNY"), NOW, NOW, "EVT-2");

        assertThat(payment.status()).isEqualTo(PaymentStatus.SUCCEEDED);
    }

    @Test
    void closeAfterSuccessShouldBeRejected() {
        PaymentOrder payment = newPayment();
        payment.markPaying(NOW);
        payment.succeed(Money.of(10_000, "CNY"), NOW, NOW, "EVT-2");

        assertThatThrownBy(() -> payment.close("业务关闭", NOW, "EVT-3"))
                .isInstanceOf(BusinessException.class)
                .extracting(ex -> ((BusinessException) ex).errorCode())
                .isEqualTo(TradeErrorCode.PAYMENT_STATE_CONFLICT);
    }

    @Test
    void succeedWithMismatchedAmountShouldBeRejected() {
        PaymentOrder payment = newPayment();
        payment.markPaying(NOW);

        assertThatThrownBy(() -> payment.succeed(Money.of(9_999, "CNY"), NOW, NOW, "EVT-2"))
                .isInstanceOf(BusinessException.class)
                .extracting(ex -> ((BusinessException) ex).errorCode())
                .isEqualTo(TradeErrorCode.PAYMENT_AMOUNT_MISMATCH);
    }

    @Test
    void cumulativeRefundShouldNotExceedPaymentAmount() {
        PaymentOrder payment = newPayment();
        payment.markPaying(NOW);
        payment.succeed(Money.of(10_000, "CNY"), NOW, NOW, "EVT-2");

        payment.markRefunded(Money.of(6_000, "CNY"), NOW);
        assertThat(payment.refundableAmount().amount()).isEqualTo(4_000L);

        assertThatThrownBy(() -> payment.markRefunded(Money.of(5_000, "CNY"), NOW))
                .isInstanceOf(BusinessException.class)
                .extracting(ex -> ((BusinessException) ex).errorCode())
                .isEqualTo(TradeErrorCode.REFUND_AMOUNT_EXCEEDED);
    }

    private PaymentOrder newPayment() {
        return PaymentOrder.create(new CreatePaymentSpec(
                "PAY20260101000001", "ORD20260101000001", "APP1", "T1", "MERCHANT_DEFAULT",
                "MOCK", "JSAPI", Money.of(10_000, "CNY"), ClientContext.empty()), NOW, "EVT-1");
    }
}
