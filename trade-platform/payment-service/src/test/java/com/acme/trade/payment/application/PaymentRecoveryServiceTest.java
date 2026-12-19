package com.acme.trade.payment.application;

import com.acme.trade.payment.domain.model.ClientContext;
import com.acme.trade.payment.domain.model.CreatePaymentSpec;
import com.acme.trade.payment.domain.model.PaymentOrder;
import com.acme.trade.payment.domain.port.PaymentChannelPort;
import com.acme.trade.payment.infrastructure.channel.MockChannelAdapter;
import com.acme.trade.payment.infrastructure.channel.WechatPayChannelAdapter;
import com.acme.trade.payment.infrastructure.config.JacksonDomainEventSerializer;
import com.acme.trade.payment.support.InMemory;
import com.acme.trade.shared.id.TimeBasedIdGenerator;
import com.acme.trade.shared.money.Money;
import com.acme.trade.shared.outbox.OutboxEventAppender;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.TransactionStatus;
import org.springframework.transaction.support.SimpleTransactionStatus;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 支付异常主动补偿测试：UNKNOWN 支付单经主动查询后恢复为终态，未确认则保持 UNKNOWN。
 */
class PaymentRecoveryServiceTest {

    private static final Instant NOW = Instant.parse("2026-01-01T00:10:00Z");
    private static final Instant STALE = NOW.minusSeconds(120);
    private static final Clock CLOCK = Clock.fixed(NOW, ZoneOffset.UTC);

    private InMemory.PaymentOrderRepository repository;
    private InMemory.OutboxStore outboxStore;
    private ObjectMapper mapper;

    @BeforeEach
    void setUp() {
        repository = new InMemory.PaymentOrderRepository();
        outboxStore = new InMemory.OutboxStore();
        mapper = new ObjectMapper().registerModule(new JavaTimeModule());
    }

    @Test
    void recoversUnknownPaymentWhenChannelReportsSuccess() {
        PaymentRecoveryService service = service(List.of(new MockChannelAdapter(mapper)));
        stuckPayment("MOCK", STALE);

        service.recover();

        assertThat(repository.findByPaymentNo("PAY1").orElseThrow().status().name()).isEqualTo("SUCCEEDED");
        assertThat(outboxStore.eventTypes()).contains("payment.succeeded");
    }

    @Test
    void keepsUnknownWhenChannelCannotConfirm() {
        PaymentRecoveryService service = service(List.of(new WechatPayChannelAdapter(mapper)));
        stuckPayment("WECHAT_PAY", STALE);

        service.recover();

        assertThat(repository.findByPaymentNo("PAY1").orElseThrow().status().name()).isEqualTo("UNKNOWN");
        assertThat(outboxStore.eventTypes()).doesNotContain("payment.succeeded");
    }

    @Test
    void ignoresPaymentsNotYetStale() {
        PaymentRecoveryService service = service(List.of(new MockChannelAdapter(mapper)));
        stuckPayment("MOCK", NOW);

        service.recover();

        assertThat(repository.findByPaymentNo("PAY1").orElseThrow().status().name()).isEqualTo("UNKNOWN");
        assertThat(outboxStore.eventTypes()).doesNotContain("payment.succeeded");
    }

    private PaymentRecoveryService service(List<PaymentChannelPort> channels) {
        var serializer = new JacksonDomainEventSerializer(mapper);
        var appender = new OutboxEventAppender(outboxStore, serializer);
        return new PaymentRecoveryService(repository, new InMemory.MerchantRouteResolver(), appender,
                new TimeBasedIdGenerator(), CLOCK, channels, NOOP_TX, 60, 50);
    }

    private void stuckPayment(String channel, Instant updatedAt) {
        PaymentOrder payment = PaymentOrder.create(new CreatePaymentSpec("PAY1", "ORD1", "APP1", "T1",
                InMemory.MerchantRouteResolver.MERCHANT_ID, channel, "JSAPI", Money.of(10_000L, "CNY"),
                ClientContext.empty()), updatedAt, "EVT-CREATE");
        payment.markPaying(updatedAt);
        payment.markUnknown("请求超时", updatedAt);
        repository.insert(payment);
    }

    private static final PlatformTransactionManager NOOP_TX = new PlatformTransactionManager() {
        @Override
        public TransactionStatus getTransaction(TransactionDefinition definition) {
            assertThat(definition.getPropagationBehavior())
                    .isEqualTo(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
            return new SimpleTransactionStatus();
        }

        @Override
        public void commit(TransactionStatus status) {
        }

        @Override
        public void rollback(TransactionStatus status) {
        }
    };
}
