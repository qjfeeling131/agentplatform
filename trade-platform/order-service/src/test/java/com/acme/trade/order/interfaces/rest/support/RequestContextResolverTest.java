package com.acme.trade.order.interfaces.rest.support;

import com.acme.trade.shared.error.BusinessException;
import com.acme.trade.shared.util.Hashing;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class RequestContextResolverTest {

    private static final String SECRET = "test-gateway-secret";
    private final RequestContextResolver resolver = new RequestContextResolver(SECRET, 300);

    @Test
    void acceptsRequestSignedByGateway() {
        MockHttpServletRequest request = request("POST", "/api/v1/orders");
        long timestamp = java.time.Instant.now().getEpochSecond();
        request.addHeader(RequestContextResolver.HEADER_APP_ID, "app-1");
        request.addHeader(RequestContextResolver.HEADER_TENANT_ID, "tenant-1");
        request.addHeader(RequestContextResolver.HEADER_TIMESTAMP, String.valueOf(timestamp));
        request.addHeader(RequestContextResolver.HEADER_SIGNATURE, Hashing.hmacSha256Hex(SECRET,
                timestamp + ".POST./api/v1/orders.app-1.tenant-1"));

        assertThat(resolver.resolve(request).tenantId()).isEqualTo("tenant-1");
    }

    @Test
    void rejectsForgedContextWithoutSignature() {
        MockHttpServletRequest request = request("POST", "/api/v1/orders");
        request.addHeader(RequestContextResolver.HEADER_APP_ID, "forged-app");
        request.addHeader(RequestContextResolver.HEADER_TENANT_ID, "forged-tenant");

        assertThatThrownBy(() -> resolver.resolve(request))
                .isInstanceOf(BusinessException.class)
                .hasMessageContaining("签名");
    }

    @Test
    void rejectsSignatureWithWrongPath() {
        MockHttpServletRequest request = request("POST", "/api/v1/orders");
        long timestamp = java.time.Instant.now().getEpochSecond();
        request.addHeader(RequestContextResolver.HEADER_APP_ID, "app-1");
        request.addHeader(RequestContextResolver.HEADER_TENANT_ID, "tenant-1");
        request.addHeader(RequestContextResolver.HEADER_TIMESTAMP, String.valueOf(timestamp));
        request.addHeader(RequestContextResolver.HEADER_SIGNATURE, Hashing.hmacSha256Hex(SECRET,
                timestamp + ".POST./api/v1/orders/other.app-1.tenant-1"));

        assertThatThrownBy(() -> resolver.resolve(request))
                .isInstanceOf(BusinessException.class)
                .hasMessageContaining("签名");
    }

    private MockHttpServletRequest request(String method, String path) {
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.setMethod(method);
        request.setRequestURI(path);
        return request;
    }
}
