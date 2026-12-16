package com.acme.trade.payment.infrastructure.client;

import com.acme.trade.payment.domain.port.OrderSnapshot;
import com.acme.trade.shared.util.Hashing;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.Test;
import org.slf4j.MDC;

import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;

class HttpOrderCenterClientTest {

    @Test
    void signsOrderLookupContext() throws Exception {
        long now = 1700000000L;
        AtomicReference<String> timestamp = new AtomicReference<>();
        AtomicReference<String> signature = new AtomicReference<>();
        AtomicReference<String> traceId = new AtomicReference<>();
        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/api/v1/orders/O-1", exchange -> {
            timestamp.set(exchange.getRequestHeaders().getFirst("X-Context-Timestamp"));
            signature.set(exchange.getRequestHeaders().getFirst("X-Context-Signature"));
            traceId.set(exchange.getRequestHeaders().getFirst("X-Trace-Id"));
            byte[] body = ("{\"orderNo\":\"O-1\",\"appId\":\"app-1\",\"tenantId\":\"tenant-1\","
                    + "\"currency\":\"CNY\",\"status\":\"CREATED\",\"amount\":{\"payableAmount\":100,"
                    + "\"paidAmount\":0,\"refundedAmount\":0}}").getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().add("Content-Type", "application/json");
            exchange.sendResponseHeaders(200, body.length);
            exchange.getResponseBody().write(body);
            exchange.close();
        });
        server.start();
        try {
            HttpOrderCenterClient client = new HttpOrderCenterClient(
                    "http://127.0.0.1:" + server.getAddress().getPort(), "context-test-secret",
                    1000, 1000, Clock.fixed(Instant.ofEpochSecond(now), ZoneOffset.UTC));
            MDC.put("traceId", "trace-payment-1");
            OrderSnapshot snapshot = client.fetchOrder("app-1", "tenant-1", "O-1");
            assertNotNull(snapshot);
        } finally {
            MDC.remove("traceId");
            server.stop(0);
        }
        String expected = Hashing.hmacSha256Hex("context-test-secret",
                "v1." + now + ".app-1.tenant-1.trace-payment-1");
        assertEquals(String.valueOf(now), timestamp.get());
        assertEquals("trace-payment-1", traceId.get());
        assertEquals(expected, signature.get());
    }
}
