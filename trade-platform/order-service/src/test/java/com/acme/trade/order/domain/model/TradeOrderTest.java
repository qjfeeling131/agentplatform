package com.acme.trade.order.domain.model;

import com.acme.trade.shared.error.BusinessException;
import com.acme.trade.shared.error.TradeErrorCode;
import com.acme.trade.shared.money.Money;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * 订单聚合状态机与金额不变量测试。
 */
class TradeOrderTest {

    private static final Instant NOW = Instant.parse("2026-01-01T00:00:00Z");
    private static final Instant EXPIRE_AT = Instant.parse("2026-01-01T00:15:00Z");

    @Test
    void createShouldRecordSnapshotAndCreatedEvent() {
        TradeOrder order = newOrder();

        assertThat(order.status()).isEqualTo(OrderStatus.CREATED);
        assertThat(order.amount().payableAmount().amount()).isEqualTo(10_000L);
        assertThat(order.amount().refundedAmount().isZero()).isTrue();
        assertThat(order.pendingEvents()).hasSize(1);
        assertThat(order.pendingEvents().get(0).eventType()).isEqualTo("order.created");
        assertThat(order.pendingHistory()).hasSize(1);
    }

    @Test
    void createShouldRejectInconsistentAmount() {
        CreateOrderSpec spec = new CreateOrderSpec("ORD1", "APP1", "T1", "SAAS", "BIZ1", null,
                List.of(new OrderItem("ITEM1", "订阅", 1, Money.of(10_000, "CNY"), Money.of(10_000, "CNY"))),
                Money.of(10_000, "CNY"), Money.of(1_000, "CNY"), Money.of(9_500, "CNY"),
                EXPIRE_AT, null);

        assertThatThrownBy(() -> TradeOrder.create(spec, NOW, "EVT1"))
                .isInstanceOf(BusinessException.class)
                .extracting(ex -> ((BusinessException) ex).errorCode())
                .isEqualTo(TradeErrorCode.ORDER_AMOUNT_INVALID);
    }

    @Test
    void cancelAfterPaidShouldBeRejected() {
        TradeOrder order = newOrder();
        order.applyPaymentSuccess(Money.of(10_000, "CNY"), NOW, NOW, "EVT2");

        assertThatThrownBy(() -> order.cancel("用户取消", "USER", NOW, "EVT3"))
                .isInstanceOf(BusinessException.class)
                .extracting(ex -> ((BusinessException) ex).errorCode())
                .isEqualTo(TradeErrorCode.ORDER_ALREADY_PAID);
    }

    @Test
    void paymentSuccessOnCancelledOrderShouldRequireManualArbitration() {
        TradeOrder order = newOrder();
        order.cancel("用户取消", "USER", NOW, "EVT2");

        assertThatThrownBy(() -> order.applyPaymentSuccess(Money.of(10_000, "CNY"), NOW, NOW, "EVT3"))
                .isInstanceOf(BusinessException.class)
                .extracting(ex -> ((BusinessException) ex).errorCode())
                .isEqualTo(TradeErrorCode.ORDER_STATE_CONFLICT);
    }

    @Test
    void partialThenFullRefundShouldFollowStateMachine() {
        TradeOrder order = newOrder();
        order.applyPaymentSuccess(Money.of(10_000, "CNY"), NOW, NOW, "EVT2");

        order.applyRefund(Money.of(4_000, "CNY"), NOW, "EVT3");
        assertThat(order.status()).isEqualTo(OrderStatus.PARTIALLY_REFUNDED);
        assertThat(order.amount().refundableAmount().amount()).isEqualTo(6_000L);

        order.applyRefund(Money.of(6_000, "CNY"), NOW, "EVT4");
        assertThat(order.status()).isEqualTo(OrderStatus.REFUNDED);
        assertThat(order.amount().refundedAmount().amount()).isEqualTo(10_000L);
    }

    @Test
    void refundShouldNotExceedPaidAmount() {
        TradeOrder order = newOrder();
        order.applyPaymentSuccess(Money.of(10_000, "CNY"), NOW, NOW, "EVT2");

        assertThatThrownBy(() -> order.applyRefund(Money.of(10_001, "CNY"), NOW, "EVT3"))
                .isInstanceOf(BusinessException.class)
                .extracting(ex -> ((BusinessException) ex).errorCode())
                .isEqualTo(TradeErrorCode.REFUND_AMOUNT_EXCEEDED);
    }

    @Test
    void closeShouldOnlyBeAllowedFromCreated() {
        TradeOrder order = newOrder();
        order.close("ORDER_EXPIRED", NOW, "EVT2");
        assertThat(order.status()).isEqualTo(OrderStatus.CLOSED);

        assertThatThrownBy(() -> order.markPaying(NOW))
                .isInstanceOf(BusinessException.class)
                .extracting(ex -> ((BusinessException) ex).errorCode())
                .isEqualTo(TradeErrorCode.ORDER_STATE_CONFLICT);
    }

    @Test
    void duplicatePaymentSuccessShouldBeIdempotent() {
        TradeOrder order = newOrder();
        order.applyPaymentSuccess(Money.of(10_000, "CNY"), NOW, NOW, "EVT2");
        order.applyPaymentSuccess(Money.of(10_000, "CNY"), NOW, NOW, "EVT3");

        assertThat(order.status()).isEqualTo(OrderStatus.PAID);
        assertThat(order.amount().paidAmount().amount()).isEqualTo(10_000L);
    }

    private TradeOrder newOrder() {
        return TradeOrder.create(new CreateOrderSpec(
                "ORD20260101000001", "APP1", "T1", "SAAS_SUBSCRIPTION", "SUB20260101001", "USER1",
                List.of(new OrderItem("PLAN001", "年度订阅", 1, Money.of(10_000, "CNY"), Money.of(10_000, "CNY"))),
                Money.of(10_000, "CNY"), Money.zero("CNY"), Money.of(10_000, "CNY"),
                EXPIRE_AT, "https://business.example.com/order-events"), NOW, "EVT1");
    }
}
