package com.acme.trade.payment.application;

import com.acme.trade.payment.application.command.CreatePaymentCommand;
import com.acme.trade.payment.application.command.CreateRefundCommand;
import com.acme.trade.payment.application.command.PayCommand;
import com.acme.trade.payment.application.view.PayResultView;
import com.acme.trade.payment.application.view.PaymentView;
import com.acme.trade.payment.application.view.RefundView;
import com.acme.trade.payment.domain.port.OrderSnapshot;
import com.acme.trade.payment.domain.port.PaymentChannelPort;
import com.acme.trade.payment.infrastructure.channel.MockChannelAdapter;
import com.acme.trade.payment.infrastructure.channel.WechatPayChannelAdapter;
import com.acme.trade.payment.infrastructure.config.JacksonDomainEventSerializer;
import com.acme.trade.payment.support.InMemory;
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
 * 支付主链路测试：建单金额核验 → 渠道支付 → 退款（全额/部分）与超额拦截。
 */
class PaymentFlowTest {

    private static final Clock CLOCK = Clock.fixed(Instant.parse("2026-01-01T00:00:00Z"), ZoneOffset.UTC);
    private static final AppContext CONTEXT = new AppContext("APP1", "T1", "TRACE1");
    private static final String ORDER_NO = "ORD20260101000001";

    private InMemory.PaymentOrderRepository paymentOrderRepository;
    private InMemory.OutboxStore outboxStore;
    private PaymentApplicationService paymentService;
    private RefundApplicationService refundService;

    @BeforeEach
    void setUp() {
        paymentOrderRepository = new InMemory.PaymentOrderRepository();
        outboxStore = new InMemory.OutboxStore();
        ObjectMapper mapper = new ObjectMapper().registerModule(new JavaTimeModule());
        var serializer = new JacksonDomainEventSerializer(mapper);
        var appender = new OutboxEventAppender(outboxStore, serializer);
        var idGenerator = new TimeBasedIdGenerator();
        var idempotencyStore = new InMemory.IdempotencyStore();
        var attempts = new InMemory.PaymentAttemptRepository();
        var refunds = new InMemory.RefundOrderRepository();
        List<PaymentChannelPort> channels = List.of(
                new MockChannelAdapter(mapper),
                new WechatPayChannelAdapter(mapper));
        var orderCenter = new InMemory.StubOrderCenter(new OrderSnapshot(
                ORDER_NO, "APP1", "T1", "CNY", 10_000L, 0L, 0L, "CREATED",
                Instant.parse("2026-01-01T00:15:00Z")));

        paymentService = new PaymentApplicationService(paymentOrderRepository, attempts, orderCenter,
                new InMemory.MerchantRouteResolver(), idempotencyStore, appender, idGenerator, CLOCK, channels);
        refundService = new RefundApplicationService(paymentOrderRepository, attempts, refunds,
                new InMemory.MerchantRouteResolver(), idempotencyStore, appender, idGenerator, CLOCK, channels);
    }

    @Test
    void createPaymentShouldUseAmountFromOrderCenter() {
        PaymentView view = paymentService.createPayment(CONTEXT, createCommand("MOCK"), "IDEM-PAY-1");

        assertThat(view.amount()).isEqualTo(10_000L);
        assertThat(view.currency()).isEqualTo("CNY");
        assertThat(view.merchantId()).isEqualTo(InMemory.MerchantRouteResolver.MERCHANT_ID);
        assertThat(view.status()).isEqualTo("CREATED");
        assertThat(outboxStore.eventTypes()).contains("payment.created");
    }

    @Test
    void createPaymentShouldRejectNonPayableOrder() {
        PaymentApplicationService service = new PaymentApplicationService(paymentOrderRepository,
                new InMemory.PaymentAttemptRepository(),
                orderCenterWithStatus("PAID"),
                new InMemory.MerchantRouteResolver(),
                new InMemory.IdempotencyStore(),
                new OutboxEventAppender(outboxStore,
                        new JacksonDomainEventSerializer(new ObjectMapper().registerModule(new JavaTimeModule()))),
                new TimeBasedIdGenerator(), CLOCK,
                List.of(new MockChannelAdapter(new ObjectMapper())));

        assertThatThrownBy(() -> service.createPayment(CONTEXT, createCommand("MOCK"), "IDEM-PAY-2"))
                .isInstanceOf(BusinessException.class)
                .extracting(ex -> ((BusinessException) ex).errorCode())
                .isEqualTo(TradeErrorCode.PAYMENT_ORDER_NOT_PAYABLE);
    }

    @Test
    void createPaymentShouldRejectChangingChannelOfActivePayment() {
        paymentService.createPayment(CONTEXT, createCommand("MOCK"), "IDEM-PAY-CH-1");

        assertThatThrownBy(() -> paymentService.createPayment(CONTEXT, createCommand("WECHAT_PAY"), "IDEM-PAY-CH-2"))
                .isInstanceOf(BusinessException.class)
                .extracting(ex -> ((BusinessException) ex).errorCode())
                .isEqualTo(TradeErrorCode.PAYMENT_STATE_CONFLICT);
    }

    @Test
    void mockChannelPaymentShouldSucceedSynchronously() {
        PaymentView created = paymentService.createPayment(CONTEXT, createCommand("MOCK"), "IDEM-PAY-1");
        PayResultView result = paymentService.pay(CONTEXT, created.paymentNo(),
                new PayCommand("JSAPI", "WECHAT_MINI_PROGRAM", "OPENID", "127.0.0.1"));

        assertThat(result.paymentStatus()).isEqualTo("SUCCEEDED");
        assertThat(result.credentialPayload()).contains("channelTradeNo");
        assertThat(outboxStore.eventTypes()).contains("payment.succeeded");
        assertThat(paymentService.getStatus(CONTEXT, created.paymentNo()).status()).isEqualTo("SUCCEEDED");
    }

    @Test
    void asyncChannelPaymentShouldStayPayingUntilCallback() {
        PaymentView created = paymentService.createPayment(CONTEXT, createCommand("WECHAT_PAY"), "IDEM-PAY-3");
        PayResultView result = paymentService.pay(CONTEXT, created.paymentNo(),
                new PayCommand("JSAPI", "WECHAT_MINI_PROGRAM", "OPENID", null));

        assertThat(result.paymentStatus()).isEqualTo("PAYING");
        assertThat(result.credentialPayload()).contains("prepayId");
        assertThat(outboxStore.eventTypes()).doesNotContain("payment.succeeded");
    }

    @Test
    void partialThenFullRefundShouldAccumulate() {
        PaymentView created = payMockPayment();
        RefundView first = refundService.createRefund(CONTEXT,
                new CreateRefundCommand(created.paymentNo(), 4_000L, "部分退款"), "IDEM-REF-1");
        assertThat(first.status()).isEqualTo("SUCCEEDED");

        RefundView second = refundService.createRefund(CONTEXT,
                new CreateRefundCommand(created.paymentNo(), 6_000L, "剩余退款"), "IDEM-REF-2");
        assertThat(second.status()).isEqualTo("SUCCEEDED");

        PaymentView payment = paymentService.getPayment(CONTEXT, created.paymentNo());
        assertThat(payment.refundedAmount()).isEqualTo(10_000L);
        assertThat(payment.refundableAmount()).isZero();
        assertThat(outboxStore.eventTypes()).contains("refund.processing", "refund.succeeded");
    }

    @Test
    void refundShouldNotExceedRefundableAmount() {
        PaymentView created = payMockPayment();
        refundService.createRefund(CONTEXT,
                new CreateRefundCommand(created.paymentNo(), 4_000L, "部分退款"), "IDEM-REF-1");

        assertThatThrownBy(() -> refundService.createRefund(CONTEXT,
                new CreateRefundCommand(created.paymentNo(), 7_000L, "超额退款"), "IDEM-REF-3"))
                .isInstanceOf(BusinessException.class)
                .extracting(ex -> ((BusinessException) ex).errorCode())
                .isEqualTo(TradeErrorCode.REFUND_AMOUNT_EXCEEDED);
    }

    @Test
    void refundShouldRejectZeroAmount() {
        PaymentView created = payMockPayment();

        assertThatThrownBy(() -> refundService.createRefund(CONTEXT,
                new CreateRefundCommand(created.paymentNo(), 0L, "零元退款"), "IDEM-REF-ZERO"))
                .isInstanceOf(BusinessException.class)
                .extracting(ex -> ((BusinessException) ex).errorCode())
                .isEqualTo(TradeErrorCode.REFUND_AMOUNT_EXCEEDED);
    }

    @Test
    void unregisteredChannelShouldBeRejectedInsteadOfReturningFakeCredential() {
        // 微信支付适配器在真实接入前不注册为 Bean，生产应直接返回渠道不支持。
        PaymentApplicationService service = new PaymentApplicationService(paymentOrderRepository,
                new InMemory.PaymentAttemptRepository(),
                orderCenterWithStatus("CREATED"),
                new InMemory.MerchantRouteResolver(),
                new InMemory.IdempotencyStore(),
                new OutboxEventAppender(outboxStore, new JacksonDomainEventSerializer(
                        new ObjectMapper().registerModule(new JavaTimeModule()))),
                new TimeBasedIdGenerator(), CLOCK,
                List.of(new MockChannelAdapter(new ObjectMapper())));

        assertThatThrownBy(() -> service.createPayment(CONTEXT, createCommand("WECHAT_PAY"), "IDEM-WX-1"))
                .isInstanceOf(BusinessException.class)
                .extracting(ex -> ((BusinessException) ex).errorCode())
                .isEqualTo(TradeErrorCode.PAYMENT_CHANNEL_UNSUPPORTED);
    }

    @Test
    void createPaymentWithSameIdempotencyKeyButDifferentRequestShouldFail() {
        paymentService.createPayment(CONTEXT, createCommand("MOCK"), "IDEM-CONFLICT-1");

        // 幂等指纹由 orderNo|channelCode|paymentMethod 构成，更换渠道即视为不同请求。
        CreatePaymentCommand differentChannel = new CreatePaymentCommand(
                ORDER_NO, "ALIPAY", "JSAPI", "WECHAT_MINI_PROGRAM", "OPENID", "127.0.0.1");
        assertThatThrownBy(() -> paymentService.createPayment(CONTEXT, differentChannel, "IDEM-CONFLICT-1"))
                .isInstanceOf(BusinessException.class)
                .extracting(ex -> ((BusinessException) ex).errorCode())
                .isEqualTo(TradeErrorCode.IDEMPOTENCY_KEY_REUSED);
    }

    @Test
    void paymentShouldBeIsolatedAcrossAppAndTenantContexts() {
        PaymentView created = paymentService.createPayment(CONTEXT, createCommand("MOCK"), "IDEM-ISO-PAY");
        AppContext otherApp = new AppContext("APP2", "T1", "TRACE2");
        AppContext otherTenant = new AppContext("APP1", "T2", "TRACE3");

        assertThatThrownBy(() -> paymentService.getPayment(otherApp, created.paymentNo()))
                .isInstanceOf(BusinessException.class)
                .extracting(ex -> ((BusinessException) ex).errorCode())
                .isEqualTo(TradeErrorCode.PAYMENT_NOT_FOUND);
        assertThatThrownBy(() -> paymentService.getPayment(otherTenant, created.paymentNo()))
                .isInstanceOf(BusinessException.class)
                .extracting(ex -> ((BusinessException) ex).errorCode())
                .isEqualTo(TradeErrorCode.PAYMENT_NOT_FOUND);

        assertThat(paymentService.getPayment(CONTEXT, created.paymentNo()).paymentNo())
                .isEqualTo(created.paymentNo());
    }

    private PaymentView payMockPayment() {
        PaymentView created = paymentService.createPayment(CONTEXT, createCommand("MOCK"), "IDEM-PAY-1");
        paymentService.pay(CONTEXT, created.paymentNo(), new PayCommand("JSAPI", "H5", "OPENID", null));
        return created;
    }

    private CreatePaymentCommand createCommand(String channelCode) {
        return new CreatePaymentCommand(ORDER_NO, channelCode, "JSAPI",
                "WECHAT_MINI_PROGRAM", "OPENID", "127.0.0.1");
    }

    private InMemory.StubOrderCenter orderCenterWithStatus(String status) {
        return new InMemory.StubOrderCenter(new OrderSnapshot(
                ORDER_NO, "APP1", "T1", "CNY", 10_000L, 0L, 0L, status,
                Instant.parse("2026-01-01T00:15:00Z")));
    }
}
