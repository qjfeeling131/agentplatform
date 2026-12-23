package com.acme.trade.event;

import com.acme.trade.event.envelope.EnvelopeCodec;
import com.acme.trade.shared.event.EventEnvelope;
import org.junit.jupiter.api.Test;

import java.time.Instant;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Envelope 序列化往返与旧扁平载荷兼容包装。
 */
class EnvelopeCodecTest {

    private final EnvelopeCodec codec = new EnvelopeCodec();

    @Test
    void shouldRoundTripFullEnvelope() {
        EventEnvelope envelope = EventEnvelope.builder()
                .eventId("EVT-1").eventType("payment.succeeded").eventVersion(1)
                .source("payment-service").tenantId("t1").appId("app1")
                .aggregateType("PAYMENT").aggregateId("PAY-1").aggregateVersion(3L)
                .occurredAt(Instant.parse("2026-12-23T10:00:00Z"))
                .publishedAt(Instant.parse("2026-12-23T10:00:01Z"))
                .traceId("trace-1").correlationId("corr-1").causationId("cause-1")
                .dataJson("{\"paymentNo\":\"PAY-1\",\"amount\":100}")
                .build();

        String json = codec.toJson(envelope);
        EventEnvelope parsed = codec.fromJson(json);

        assertEquals("EVT-1", parsed.eventId());
        assertEquals("payment.succeeded", parsed.eventType());
        assertEquals(1, parsed.eventVersion());
        assertEquals("payment-service", parsed.source());
        assertEquals("t1", parsed.tenantId());
        assertEquals("app1", parsed.appId());
        assertEquals("PAYMENT", parsed.aggregateType());
        assertEquals("PAY-1", parsed.aggregateId());
        assertEquals(3L, parsed.aggregateVersion());
        assertEquals(Instant.parse("2026-12-23T10:00:00Z"), parsed.occurredAt());
        assertEquals("trace-1", parsed.traceId());
        assertEquals("corr-1", parsed.correlationId());
        assertEquals("cause-1", parsed.causationId());
        assertTrue(parsed.dataJson().contains("\"paymentNo\":\"PAY-1\""));
        assertTrue(parsed.dataJson().contains("100"));
    }

    @Test
    void shouldWrapLegacyFlatPayloadUsingHeaderEventType() {
        String legacy = "{\"eventId\":\"EVT-2\",\"occurredAt\":\"2026-12-23T10:00:00Z\","
                + "\"paymentNo\":\"PAY-2\",\"orderNo\":\"ORD-2\",\"appId\":\"app1\",\"tenantId\":\"t1\","
                + "\"currency\":\"CNY\",\"amount\":888}";

        EventEnvelope envelope = codec.decodeIncoming(legacy, "EVT-2", "payment.succeeded", "payment-service");

        assertEquals("EVT-2", envelope.eventId());
        assertEquals("payment.succeeded", envelope.eventType());
        assertEquals("PAYMENT", envelope.aggregateType());
        assertEquals("PAY-2", envelope.aggregateId());
        assertEquals("app1", envelope.appId());
        assertEquals("t1", envelope.tenantId());
        assertNotNull(envelope.occurredAt());
        // data 必须保留原始领域字段
        assertTrue(envelope.dataJson().contains("ORD-2"));
        assertTrue(envelope.dataJson().contains("888"));

        // 包装后再序列化必须是合法 Envelope，且可被严格解析
        EventEnvelope roundTripped = codec.fromJson(codec.toJson(envelope));
        assertEquals("payment.succeeded", roundTripped.eventType());
        assertTrue(roundTripped.dataJson().contains("PAY-2"));
    }

    @Test
    void shouldDetectEnvelopeWithoutFallback() {
        EventEnvelope original = EventEnvelope.builder()
                .eventId("EVT-3").eventType("order.cancelled").source("order-service")
                .aggregateType("ORDER").aggregateId("ORD-3")
                .occurredAt(Instant.now()).dataJson("{}").build();
        String json = codec.toJson(original);

        EventEnvelope decoded = codec.decodeIncoming(json, null, null, null);
        assertEquals("EVT-3", decoded.eventId());
        assertEquals("order.cancelled", decoded.eventType());
    }
}
