package com.acme.trade.payment.infrastructure.client;

import com.acme.trade.payment.domain.port.OrderCenterPort;
import com.acme.trade.payment.domain.port.OrderSnapshot;
import com.acme.trade.shared.error.BusinessException;
import com.acme.trade.shared.error.SystemException;
import com.acme.trade.shared.error.TradeErrorCode;
import com.acme.trade.shared.util.Hashing;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.MediaType;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;

import java.time.Clock;
import java.time.Instant;
import java.util.UUID;

/**
 * 订单中心 HTTP 客户端：支付金额必须来自订单中心的权威数据。
 */
@Component
public class HttpOrderCenterClient implements OrderCenterPort {

    private static final Logger log = LoggerFactory.getLogger(HttpOrderCenterClient.class);

    private final RestClient restClient;
    private final String sharedSecret;
    private final Clock clock;

    public HttpOrderCenterClient(
            @Value("${trade.order-center.base-url}") String baseUrl,
            @Value("${trade.internal.shared-secret}") String sharedSecret,
            @Value("${trade.order-center.connect-timeout-ms:2000}") int connectTimeoutMs,
            @Value("${trade.order-center.read-timeout-ms:5000}") int readTimeoutMs,
            Clock clock) {
        SimpleClientHttpRequestFactory requestFactory = new SimpleClientHttpRequestFactory();
        requestFactory.setConnectTimeout(connectTimeoutMs);
        requestFactory.setReadTimeout(readTimeoutMs);
        this.restClient = RestClient.builder().baseUrl(baseUrl).requestFactory(requestFactory).build();
        this.sharedSecret = sharedSecret;
        this.clock = clock;
    }

    @Override
    public OrderSnapshot fetchOrder(String appId, String tenantId, String orderNo) {
        long timestamp = clock.instant().getEpochSecond();
        String traceId = MDC.get("traceId");
        if (traceId == null || traceId.isBlank()) {
            traceId = UUID.randomUUID().toString().replace("-", "");
        }
        String signature = Hashing.contextSignature(sharedSecret, timestamp, appId, tenantId, traceId);
        try {
            OrderResponse response = restClient.get()
                    .uri("/api/v1/orders/{orderNo}", orderNo)
                    .accept(MediaType.APPLICATION_JSON)
                    .header("X-App-Id", appId)
                    .header("X-Tenant-Id", tenantId)
                    .header("X-Trace-Id", traceId)
                    .header("X-Context-Timestamp", String.valueOf(timestamp))
                    .header("X-Context-Signature", signature)
                    .retrieve()
                    .body(OrderResponse.class);
            if (response == null || response.amount() == null) {
                throw new SystemException(TradeErrorCode.DEPENDENCY_UNAVAILABLE, "订单中心返回空响应: " + orderNo);
            }
            return new OrderSnapshot(
                    response.orderNo(),
                    response.appId(),
                    response.tenantId(),
                    response.currency(),
                    response.amount().payableAmount(),
                    response.amount().paidAmount(),
                    response.amount().refundedAmount(),
                    response.status(),
                    response.expireAt());
        } catch (HttpClientErrorException.NotFound e) {
            throw new BusinessException(TradeErrorCode.ORDER_NOT_FOUND, "订单不存在: " + orderNo);
        } catch (HttpClientErrorException e) {
            throw new BusinessException(TradeErrorCode.DEPENDENCY_UNAVAILABLE,
                    "订单中心拒绝请求: " + e.getStatusCode());
        } catch (RestClientException e) {
            log.error("调用订单中心失败 orderNo={}", orderNo, e);
            throw new SystemException(TradeErrorCode.DEPENDENCY_UNAVAILABLE, "调用订单中心失败", e);
        }
    }

    /**
     * 订单中心查询响应（只取支付所需字段）。
     */
    @JsonIgnoreProperties(ignoreUnknown = true)
    record OrderResponse(
            String orderNo,
            String appId,
            String tenantId,
            String currency,
            AmountView amount,
            String status,
            Instant expireAt) {

        @JsonIgnoreProperties(ignoreUnknown = true)
        record AmountView(long totalAmount, long discountAmount, long payableAmount,
                          long paidAmount, long refundedAmount, long refundableAmount) {
        }
    }
}
