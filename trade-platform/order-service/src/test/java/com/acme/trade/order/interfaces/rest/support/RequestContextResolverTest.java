package com.acme.trade.order.interfaces.rest.support;

import com.acme.trade.shared.error.BusinessException;
import com.acme.trade.shared.util.Hashing;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;

import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;

class RequestContextResolverTest {

    private static final String SECRET = "context-test-secret";
    private static final long NOW = 1700000000L;
    private final RequestContextResolver resolver = new RequestContextResolver(
            SECRET, 300, Clock.fixed(Instant.ofEpochSecond(NOW), ZoneOffset.UTC));

    @Test
    void resolvesCorrectlySignedContext() {
        MockHttpServletRequest request = request(NOW, "tenant-1", "tenant-1");
        assertNotNull(resolver.resolve(request));
    }

    @Test
    void rejectsUnsignedForgedContext() {
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.addHeader(RequestContextResolver.HEADER_APP_ID, "app-1");
        request.addHeader(RequestContextResolver.HEADER_TENANT_ID, "tenant-1");
        request.addHeader(RequestContextResolver.HEADER_TRACE_ID, "trace-1");
        assertThrows(BusinessException.class, () -> resolver.resolve(request));
    }

    @Test
    void rejectsTamperedTenant() {
        MockHttpServletRequest request = request(NOW, "tenant-1", "tenant-2");
        assertThrows(BusinessException.class, () -> resolver.resolve(request));
    }

    @Test
    void rejectsExpiredContext() {
        MockHttpServletRequest request = request(NOW - 301, "tenant-1", "tenant-1");
        assertThrows(BusinessException.class, () -> resolver.resolve(request));
    }

    private MockHttpServletRequest request(long timestamp, String signedTenant, String actualTenant) {
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.addHeader(RequestContextResolver.HEADER_APP_ID, "app-1");
        request.addHeader(RequestContextResolver.HEADER_TENANT_ID, actualTenant);
        request.addHeader(RequestContextResolver.HEADER_TRACE_ID, "trace-1");
        request.addHeader(RequestContextResolver.HEADER_CONTEXT_TIMESTAMP, String.valueOf(timestamp));
        request.addHeader(RequestContextResolver.HEADER_CONTEXT_SIGNATURE,
                Hashing.contextSignature(SECRET, timestamp, "app-1", signedTenant, "trace-1"));
        return request;
    }
}
