package com.acme.trade.payment.application;

import com.acme.trade.payment.application.command.CreatePaymentCommand;
import com.acme.trade.payment.application.command.PayCommand;
import com.acme.trade.payment.application.view.PaymentView;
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
import com.acme.trade.shared.util.Hashing;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * 渠道回调测试：验签、回调幂等、异步支付最终一致。
 */
class ChannelNotificationServiceTest {

    private static final Clock CLOCK = Clock.fixed(Instant.parse("2026-01-01T00:00:00Z"), ZoneOffset.UTC);
    private static final AppContext CONTEXT = new AppContext("APP1", "T1", "TRACE1");
    private static final String ORDER_NO = "ORD20260101000001";

    private InMemory.OutboxStore outboxStore;
    private PaymentApplicationService paymentService;
    private ChannelNotificationService notificationService;

    @BeforeEach
    void setUp() {
        outboxStore = new InMemory.OutboxStore();
        ObjectMapper mapper = new ObjectMapper().registerModule(new JavaTimeModule());
        var serializer = new JacksonDomainEventSerializer(mapper);
        var appender = new OutboxEventAppender(outboxStore, serializer);
        var idGenerator = new TimeBasedIdGenerator();
        var paymentOrders = new InMemory.PaymentOrderRepository();
        var attempts = new InMemory.PaymentAttemptRepository();
        List<PaymentChannelPort> channels = List.of(new MockChannelAdapter(mapper), new WechatPayChannelAdapter(mapper));
        var resolver = new InMemory.MerchantRouteResolver();

        paymentService = new PaymentApplicationService(paymentOrders, attempts,
                new InMemory.StubOrderCenter(new OrderSnapshot(ORDER_NO, "APP1", "T1", "CNY",
                        10_000L, 0L, 0L, "CREATED", Instant.parse("2026-01-01T00:15:00Z"))),
                resolver, new InMemory.IdempotencyStore(), appender, idGenerator, CLOCK, channels);

        notificationService = new ChannelNotificationService(paymentOrders,
                new InMemory.RefundOrderRepository(), new InMemory.PaymentNotificationStore(),
                resolver, appender, idGenerator, CLOCK, channels);
    }

    @Test
    void verifiedCallbackShouldMovePaymentToSucceeded() {
        String paymentNo = pendingWechatPayment();
        String body = notificationBody("NTF-1", paymentNo, "SUCCESS");

        notificationService.handleNotification("WECHAT_PAY", signatureHeaders(body), body);

        assertThat(paymentService.getStatus(CONTEXT, paymentNo).status()).isEqualTo("SUCCEEDED");
        assertThat(outboxStore.eventTypes()).contains("payment.succeeded");
    }

    @Test
    void duplicateCallbackShouldBeIgnored() {
        String paymentNo = pendingWechatPayment();
        String body = notificationBody("NTF-1", paymentNo, "SUCCESS");

        notificationService.handleNotification("WECHAT_PAY", signatureHeaders(body), body);
        int eventsAfterFirst = outboxStore.messages().size();
        notificationService.handleNotification("WECHAT_PAY", signatureHeaders(body), body);

        assertThat(outboxStore.messages()).hasSize(eventsAfterFirst);
    }

    @Test
    void invalidSignatureShouldBeRejected() {
        String paymentNo = pendingWechatPayment();
        String body = notificationBody("NTF-2", paymentNo, "SUCCESS");

        assertThatThrownBy(() -> notificationService.handleNotification("WECHAT_PAY",
                Map.of("X-Channel-Signature", "bad-signature"), body))
                .isInstanceOf(BusinessException.class)
                .extracting(ex -> ((BusinessException) ex).errorCode())
                .isEqualTo(TradeErrorCode.SIGNATURE_INVALID);
    }

    private String pendingWechatPayment() {
        PaymentView created = paymentService.createPayment(CONTEXT,
                new CreatePaymentCommand(ORDER_NO, "WECHAT_PAY", "JSAPI", "WECHAT_MINI_PROGRAM",
                        "OPENID", null), "IDEM-PAY-1");
        paymentService.pay(CONTEXT, created.paymentNo(), new PayCommand("JSAPI", "WECHAT_MINI_PROGRAM", "OPENID", null));
        return created.paymentNo();
    }

    private String notificationBody(String notificationId, String paymentNo, String status) {
        return """
                {"notificationId":"%s","merchantId":"MERCHANT_DEFAULT","paymentNo":"%s",
                 "status":"%s","amount":10000,"currency":"CNY","occurredAt":"2026-01-01T00:02:00Z"}
                """.formatted(notificationId, paymentNo, status);
    }

    private Map<String, String> signatureHeaders(String body) {
        return Map.of("X-Channel-Signature",
                Hashing.hmacSha256Hex(InMemory.MerchantRouteResolver.SIGN_SECRET, body));
    }
}
