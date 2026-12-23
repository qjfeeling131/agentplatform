package com.acme.trade.event;

import com.acme.trade.event.backoff.BackoffPolicy;
import com.acme.trade.event.config.EventBusProperties;
import com.acme.trade.event.consume.ConsumptionOutcome;
import com.acme.trade.event.consume.EventConsumptionTemplate;
import com.acme.trade.event.envelope.EnvelopeCodec;
import com.acme.trade.event.store.DeadLetterRow;
import com.acme.trade.event.store.EventBusJdbcStore;
import com.acme.trade.event.store.RetryRow;
import com.acme.trade.shared.event.EventEnvelope;
import org.h2.jdbcx.JdbcDataSource;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.core.io.ClassPathResource;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.init.ResourceDatabasePopulator;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;

import java.time.Instant;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Inbox 幂等、失败退避重试、上限入 DLQ、重试后恢复的 H2 集成测试（V1.1 测试矩阵 2/4/5）。
 */
class EventBusJdbcIntegrationTest {

    private static final String CONSUMER = "test-consumer";

    private EventBusJdbcStore store;
    private EventConsumptionTemplate template;
    private JdbcTemplate jdbcTemplate;

    @BeforeEach
    void setUp() {
        JdbcDataSource dataSource = new JdbcDataSource();
        dataSource.setURL("jdbc:h2:mem:eventbus_it;MODE=PostgreSQL;DATABASE_TO_LOWER=TRUE;DB_CLOSE_DELAY=-1");
        dataSource.setUser("sa");
        new ResourceDatabasePopulator(new ClassPathResource("schema.sql")).execute(dataSource);

        jdbcTemplate = new JdbcTemplate(dataSource);
        store = new EventBusJdbcStore(jdbcTemplate);
        PlatformTransactionManager txManager = new DataSourceTransactionManager(dataSource);

        EventBusProperties properties = new EventBusProperties();
        properties.getRetry().setMaxAttempts(3);
        BackoffPolicy backoff = new BackoffPolicy(10, 2.0, 1000, 0.0, new java.util.Random(1));
        template = new EventConsumptionTemplate(txManager, store, backoff, properties, new EnvelopeCodec());
    }

    private EventEnvelope envelope(String eventId, String eventType) {
        return EventEnvelope.builder()
                .eventId(eventId).eventType(eventType).source("payment-service")
                .aggregateType("PAYMENT").aggregateId("PAY-" + eventId)
                .occurredAt(Instant.now()).dataJson("{\"eventId\":\"" + eventId + "\"}")
                .build();
    }

    @Test
    void duplicateDeliveryShouldProcessBusinessOnlyOnce() {
        AtomicInteger calls = new AtomicInteger();
        EventEnvelope env = envelope("EVT-IDEM-1", "payment.succeeded");

        ConsumptionOutcome first = template.consume(CONSUMER, env, e -> calls.incrementAndGet());
        ConsumptionOutcome second = template.consume(CONSUMER, env, e -> calls.incrementAndGet());

        assertEquals(ConsumptionOutcome.PROCESSED, first);
        assertEquals(ConsumptionOutcome.DUPLICATE, second);
        assertEquals(1, calls.get());
        assertEquals(0L, store.countInboxByStatus("FAILED"));
    }

    @Test
    void failureShouldScheduleRetryThenRecover() {
        EventEnvelope env = envelope("EVT-RETRY-1", "payment.succeeded");

        ConsumptionOutcome failed = template.consume(CONSUMER, env, e -> {
            throw new IllegalStateException("simulated conflict");
        });
        assertEquals(ConsumptionOutcome.RETRY_SCHEDULED, failed);
        assertEquals(1L, store.countRetryByStatus("PENDING"));
        assertEquals(1L, store.countInboxByStatus("FAILED"));

        List<RetryRow> due = store.findDueRetries(10, Instant.now().plusSeconds(60));
        assertEquals(1, due.size());
        assertEquals("payment.events.v1", due.get(0).exchangeName());
        assertEquals("payment.payment.succeeded", due.get(0).routingKey());
        assertTrue(due.get(0).envelopePayload().contains("EVT-RETRY-1"));

        // 模拟调度器重投后消费成功（同一 eventId）
        ConsumptionOutcome recovered = template.consume(CONSUMER, env, e -> { });
        assertEquals(ConsumptionOutcome.PROCESSED, recovered);
        assertEquals(0L, store.countInboxByStatus("FAILED"));
    }

    @Test
    void shouldEnterDeadLetterAfterMaxAttemptsAndSupportReplayAudit() {
        EventBusProperties properties = new EventBusProperties();
        properties.getRetry().setMaxAttempts(2);
        BackoffPolicy backoff = new BackoffPolicy(1, 2.0, 100, 0.0, new java.util.Random(1));
        JdbcDataSource dataSource = new JdbcDataSource();
        dataSource.setURL("jdbc:h2:mem:eventbus_dlq;MODE=PostgreSQL;DATABASE_TO_LOWER=TRUE;DB_CLOSE_DELAY=-1");
        dataSource.setUser("sa");
        new ResourceDatabasePopulator(new ClassPathResource("schema.sql")).execute(dataSource);
        EventBusJdbcStore dlqStore = new EventBusJdbcStore(new JdbcTemplate(dataSource));
        EventConsumptionTemplate dlqTemplate = new EventConsumptionTemplate(
                new DataSourceTransactionManager(dataSource), dlqStore, backoff, properties, new EnvelopeCodec());

        EventEnvelope env = envelope("EVT-DLQ-1", "order.cancelled");
        ConsumptionOutcome first = dlqTemplate.consume(CONSUMER, env, e -> {
            throw new RuntimeException("boom-1");
        });
        ConsumptionOutcome second = dlqTemplate.consume(CONSUMER, env, e -> {
            throw new RuntimeException("boom-2");
        });

        assertEquals(ConsumptionOutcome.RETRY_SCHEDULED, first);
        assertEquals(ConsumptionOutcome.DEAD_LETTERED, second);
        assertEquals(1L, dlqStore.countDeadLetters("DEAD"));

        List<DeadLetterRow> rows = dlqStore.listDeadLetters("DEAD", 10);
        assertEquals(1, rows.size());
        DeadLetterRow row = rows.get(0);
        assertEquals("EVT-DLQ-1", row.eventId());
        assertEquals("order.events.v1", row.exchangeName());
        assertEquals("order.order.cancelled", row.routingKey());
        assertTrue(row.failureReason().contains("MAX_RETRY_EXCEEDED"));

        dlqStore.markDeadLetterReplayed(row.id(), "ops-tester", Instant.now());
        DeadLetterRow replayed = dlqStore.findDeadLetter(row.id()).orElseThrow();
        assertEquals("REPLAYED", replayed.status());
        assertEquals(1, replayed.replayCount());
        assertEquals("ops-tester", replayed.replayedBy());
    }

    @Test
    void storeShouldMapRowsWithAllColumns() {
        EventEnvelope env = envelope("EVT-ROW-1", "refund.succeeded");
        store.recordRetryFailure(CONSUMER, env, "{\"x\":1}", "payment.events.v1",
                "payment.refund.succeeded", "err", 5, Instant.now().plusSeconds(2), Instant.now());
        RetryRow row = store.findDueRetries(10, Instant.now().plusSeconds(10)).get(0);
        assertEquals("refund.succeeded", row.eventType());
        assertEquals(1, row.attempts());
        assertEquals(5, row.maxAttempts());
        assertEquals("PENDING", row.status());
        assertFalse(row.envelopePayload().isBlank());
    }
}
