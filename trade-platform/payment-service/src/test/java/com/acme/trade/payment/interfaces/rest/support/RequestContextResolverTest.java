package com.acme.trade.payment.interfaces.rest.support;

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
        assertNotNull(resolver.resolve(request(NOW, "tenant-1")));
    }

    @Test
    void rejectsTamperedContext() {
        MockHttpServletRequest request = request(NOW, "tenant-1");
        request.removeHeader(RequestContextResolver.HEADER_TENANT_ID);
        request.addHeader(RequestContextResolver.HEADER_TENANT_ID, "tenant-2");
        assertThrows(BusinessException.class, () -> resolver.resolve(request));
    }

    @Test
    void rejectsMissingSignature() {
        MockHttpServletRequest request = request(NOW, "tenant-1");
        request.removeHeader(RequestContextResolver.HEADER_CONTEXT_SIGNATURE);
        assertThrows(BusinessException.class, () -> resolver.resolve(request));
    }

    private MockHttpServletRequest request(long timestamp, String tenantId) {
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.addHeader(RequestContextResolver.HEADER_APP_ID, "app-1");
        request.addHeader(RequestContextResolver.HEADER_TENANT_ID, tenantId);
        request.addHeader(RequestContextResolver.HEADER_TRACE_ID, "trace-1");
        request.addHeader(RequestContextResolver.HEADER_CONTEXT_TIMESTAMP, String.valueOf(timestamp));
        request.addHeader(RequestContextResolver.HEADER_CONTEXT_SIGNATURE,
                Hashing.contextSignature(SECRET, timestamp, "app-1", tenantId, "trace-1"));
        return request;
    }
}
