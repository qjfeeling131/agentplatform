package com.acme.trade.order.application;

import com.acme.trade.order.application.command.CancelOrderCommand;
import com.acme.trade.order.application.command.CreateOrderCommand;
import com.acme.trade.order.application.view.OrderView;
import com.acme.trade.order.domain.model.OrderStatus;
import com.acme.trade.order.infrastructure.config.JacksonDomainEventSerializer;
import com.acme.trade.order.support.InMemory;
import com.acme.trade.shared.context.AppContext;
import com.acme.trade.shared.error.BusinessException;
import com.acme.trade.shared.error.TradeErrorCode;
import com.acme.trade.shared.id.TimeBasedIdGenerator;
import com.acme.trade.shared.outbox.OutboxEventAppender;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * 订单用例测试：覆盖幂等、事件驱动状态流转与仲裁规则，全部不依赖数据库。
 */
class OrderApplicationServiceTest {

    private static final Clock CLOCK = Clock.fixed(Instant.parse("2026-01-01T00:00:00Z"), ZoneOffset.UTC);
    private static final AppContext CONTEXT = new AppContext("APP1", "T1", "TRACE1");
    private static final AppContext OTHER_APP_CONTEXT = new AppContext("APP2", "T1", "TRACE2");
    private static final AppContext OTHER_TENANT_CONTEXT = new AppContext("APP1", "T2", "TRACE3");

    private InMemory.OrderRepository orderRepository;
    private InMemory.RefundViewRepository refundViewRepository;
    private InMemory.OutboxStore outboxStore;
    private OutboxEventAppender outboxEventAppender;
    private OrderApplicationService applicationService;
    private OrderPaymentEventHandler eventHandler;

    @BeforeEach
    void setUp() {
        orderRepository = new InMemory.OrderRepository();
        refundViewRepository = new InMemory.RefundViewRepository();
        outboxStore = new InMemory.OutboxStore();
        var serializer = new JacksonDomainEventSerializer(new ObjectMapper().registerModule(new JavaTimeModule()));
        outboxEventAppender = new OutboxEventAppender(outboxStore, serializer);
        var idGenerator = new TimeBasedIdGenerator();
        applicationService = new OrderApplicationService(orderRepository, refundViewRepository,
                new InMemory.IdempotencyStore(), outboxEventAppender, idGenerator, CLOCK);
        eventHandler = new OrderPaymentEventHandler(orderRepository, refundViewRepository,
                new InMemory.EventConsumptionStore(), outboxEventAppender, serializer, idGenerator, CLOCK);
    }

    @Test
    void createOrderShouldPersistSnapshotAndPublishCreatedEvent() {
        OrderView view = applicationService.createOrder(CONTEXT, newCommand("SUB1"), "IDEM-1");

        assertThat(view.status()).isEqualTo(OrderStatus.CREATED.name());
        assertThat(view.amount().payableAmount()).isEqualTo(10_000L);
        assertThat(view.items()).hasSize(1);
        assertThat(outboxStore.messages()).hasSize(1);
        assertThat(outboxStore.messages().get(0).eventType()).isEqualTo("order.created");
    }

    @Test
    void createOrderWithSameIdempotencyKeyShouldReturnSameOrder() {
        OrderView first = applicationService.createOrder(CONTEXT, newCommand("SUB1"), "IDEM-1");
        OrderView second = applicationService.createOrder(CONTEXT, newCommand("SUB1"), "IDEM-1");

        assertThat(second.orderNo()).isEqualTo(first.orderNo());
        assertThat(orderRepository.size()).isEqualTo(1);
        assertThat(outboxStore.messages()).hasSize(1);
    }

    @Test
    void createOrderWithDifferentRequestOnSameIdempotencyKeyShouldFail() {
        applicationService.createOrder(CONTEXT, newCommand("SUB1"), "IDEM-1");

        assertThatThrownBy(() -> applicationService.createOrder(CONTEXT, newCommand("SUB2"), "IDEM-1"))
                .isInstanceOf(BusinessException.class)
                .extracting(ex -> ((BusinessException) ex).errorCode())
                .isEqualTo(TradeErrorCode.IDEMPOTENCY_KEY_REUSED);
    }

    @Test
    void duplicateBizOrderNoShouldReturnExistingOrder() {
        OrderView first = applicationService.createOrder(CONTEXT, newCommand("SUB1"), "IDEM-1");
        OrderView second = applicationService.createOrder(CONTEXT, newCommand("SUB1"), "IDEM-2");

        assertThat(second.orderNo()).isEqualTo(first.orderNo());
        assertThat(orderRepository.size()).isEqualTo(1);
    }

    @Test
    void paymentSucceededEventShouldMoveOrderToPaid() {
        OrderView created = applicationService.createOrder(CONTEXT, newCommand("SUB1"), "IDEM-1");

        boolean firstTime = eventHandler.handle("EVT-PAY-1", "payment.succeeded", """
                {"paymentNo":"PAY1","orderNo":"%s","appId":"APP1","tenantId":"T1",
                 "currency":"CNY","amount":10000,"paidAt":"2026-01-01T00:01:00Z"}
                """.formatted(created.orderNo()));

        assertThat(firstTime).isTrue();
        OrderView paid = applicationService.getOrder(CONTEXT, created.orderNo());
        assertThat(paid.status()).isEqualTo(OrderStatus.PAID.name());
        assertThat(paid.amount().paidAmount()).isEqualTo(10_000L);
        assertThat(paid.paidAt()).isEqualTo(Instant.parse("2026-01-01T00:01:00Z"));
        assertThat(outboxStore.messages())
                .extracting(message -> message.eventType())
                .contains("order.paid");
    }

    @Test
    void duplicatePaymentEventShouldBeIgnored() {
        OrderView created = applicationService.createOrder(CONTEXT, newCommand("SUB1"), "IDEM-1");
        String payload = """
                {"paymentNo":"PAY1","orderNo":"%s","appId":"APP1","tenantId":"T1",
                 "currency":"CNY","amount":10000,"paidAt":"2026-01-01T00:01:00Z"}
                """.formatted(created.orderNo());

        assertThat(eventHandler.handle("EVT-PAY-1", "payment.succeeded", payload)).isTrue();
        assertThat(eventHandler.handle("EVT-PAY-1", "payment.succeeded", payload)).isFalse();
        assertThat(applicationService.getOrder(CONTEXT, created.orderNo()).amount().paidAmount())
                .isEqualTo(10_000L);
    }

    @Test
    void cancelAfterPaymentShouldBeRejected() {
        OrderView created = applicationService.createOrder(CONTEXT, newCommand("SUB1"), "IDEM-1");
        eventHandler.handle("EVT-PAY-1", "payment.succeeded", """
                {"paymentNo":"PAY1","orderNo":"%s","appId":"APP1","tenantId":"T1",
                 "currency":"CNY","amount":10000,"paidAt":"2026-01-01T00:01:00Z"}
                """.formatted(created.orderNo()));

        assertThatThrownBy(() -> applicationService.cancelOrder(CONTEXT,
                new CancelOrderCommand(created.orderNo(), "用户取消", "USER")))
                .isInstanceOf(BusinessException.class)
                .extracting(ex -> ((BusinessException) ex).errorCode())
                .isEqualTo(TradeErrorCode.ORDER_ALREADY_PAID);
    }

    @Test
    void latePaymentCreatedOnCancelledOrderShouldBeIgnoredAsBusinessRejection() {
        OrderView created = applicationService.createOrder(CONTEXT, newCommand("SUB-RACE"), "IDEM-RACE-1");
        applicationService.cancelOrder(CONTEXT,
                new CancelOrderCommand(created.orderNo(), "用户先取消", "USER"));
        int outboxAfterCancel = outboxStore.messages().size();

        String payload = """
                {"paymentNo":"PAY-RACE-1","orderNo":"%s","appId":"APP1","tenantId":"T1",
                 "currency":"CNY","amount":10000,"occurredAt":"2026-01-01T00:00:01Z"}
                """.formatted(created.orderNo());

        // V1.1 §5.1：订单已取消时 payment.created 属业务拒绝，必须正常收敛（首消费返回 true），
        // 而不是抛出 ORDER_STATE_CONFLICT 进入重试/DLQ。
        boolean firstTime = eventHandler.handle("EVT-PC-RACE-1", "payment.created", payload);
        assertThat(firstTime).isTrue();

        OrderView after = applicationService.getOrder(CONTEXT, created.orderNo());
        assertThat(after.status()).isEqualTo(OrderStatus.CANCELLED.name());
        // 跳过状态机：不得追加 PAYING 相关领域事件
        assertThat(outboxStore.messages()).hasSize(outboxAfterCancel);

        // 同 eventId 重投被消费台账幂等拦截，订单状态保持不变
        assertThat(eventHandler.handle("EVT-PC-RACE-1", "payment.created", payload)).isFalse();
        assertThat(applicationService.getOrder(CONTEXT, created.orderNo()).status())
                .isEqualTo(OrderStatus.CANCELLED.name());
    }

    @Test
    void refundSucceededEventShouldUpdateOrderAndRefundView() {
        OrderView created = applicationService.createOrder(CONTEXT, newCommand("SUB1"), "IDEM-1");
        eventHandler.handle("EVT-PAY-1", "payment.succeeded", """
                {"paymentNo":"PAY1","orderNo":"%s","appId":"APP1","tenantId":"T1",
                 "currency":"CNY","amount":10000,"paidAt":"2026-01-01T00:01:00Z"}
                """.formatted(created.orderNo()));

        eventHandler.handle("EVT-REF-1", "refund.succeeded", """
                {"refundNo":"REF1","paymentNo":"PAY1","orderNo":"%s","appId":"APP1","tenantId":"T1",
                 "currency":"CNY","refundAmount":3000,"refundedTotalAmount":3000,
                 "succeededAt":"2026-01-01T00:05:00Z"}
                """.formatted(created.orderNo()));

        OrderView refunded = applicationService.getOrder(CONTEXT, created.orderNo());
        assertThat(refunded.status()).isEqualTo(OrderStatus.PARTIALLY_REFUNDED.name());
        assertThat(refunded.amount().refundedAmount()).isEqualTo(3_000L);
        assertThat(refunded.amount().refundableAmount()).isEqualTo(7_000L);
        assertThat(refundViewRepository.findByOrderNo("APP1", "T1", created.orderNo())).hasSize(1);
    }

    @Test
    void expiredOrderShouldBeClosedByScheduledJob() {
        applicationService.createOrder(CONTEXT, newCommand("SUB1"), "IDEM-1");

        Clock later = Clock.fixed(Instant.parse("2026-01-01T00:30:00Z"), ZoneOffset.UTC);
        OrderApplicationService closingService = new OrderApplicationService(orderRepository,
                refundViewRepository, new InMemory.IdempotencyStore(), outboxEventAppender,
                new TimeBasedIdGenerator(), later);
        int closed = closingService.closeExpiredOrders(10);

        assertThat(closed).isEqualTo(1);
        assertThat(outboxStore.messages())
                .extracting(message -> message.eventType())
                .contains("order.closed");
    }

    @Test
    void orderShouldBeIsolatedAcrossAppAndTenantContexts() {
        OrderView created = applicationService.createOrder(CONTEXT, newCommand("SUB-ISO"), "IDEM-ISO-1");

        // 不同 App 或不同租户读取同一订单号均按“不存在”处理，避免泄露资源存在性。
        assertThatThrownBy(() -> applicationService.getOrder(OTHER_APP_CONTEXT, created.orderNo()))
                .isInstanceOf(BusinessException.class)
                .extracting(ex -> ((BusinessException) ex).errorCode())
                .isEqualTo(TradeErrorCode.ORDER_NOT_FOUND);
        assertThatThrownBy(() -> applicationService.getOrder(OTHER_TENANT_CONTEXT, created.orderNo()))
                .isInstanceOf(BusinessException.class)
                .extracting(ex -> ((BusinessException) ex).errorCode())
                .isEqualTo(TradeErrorCode.ORDER_NOT_FOUND);

        // 越权取消在加载聚合阶段即被拒绝，订单仍归属原上下文且保持 CREATED。
        assertThatThrownBy(() -> applicationService.cancelOrder(OTHER_APP_CONTEXT,
                new CancelOrderCommand(created.orderNo(), "越权取消", "INTRUDER")))
                .isInstanceOf(BusinessException.class)
                .extracting(ex -> ((BusinessException) ex).errorCode())
                .isEqualTo(TradeErrorCode.ORDER_NOT_FOUND);

        OrderView owned = applicationService.getOrder(CONTEXT, created.orderNo());
        assertThat(owned.status()).isEqualTo(OrderStatus.CREATED.name());
    }

    private CreateOrderCommand newCommand(String bizOrderNo) {
        return new CreateOrderCommand(
                "SAAS_SUBSCRIPTION",
                bizOrderNo,
                "USER1",
                "CNY",
                10_000L,
                0L,
                10_000L,
                List.of(new CreateOrderCommand.Item("PLAN001", "年度订阅", 1, 10_000L, 10_000L)),
                Instant.parse("2026-01-01T00:15:00Z"),
                "https://business.example.com/order-events");
    }
}
