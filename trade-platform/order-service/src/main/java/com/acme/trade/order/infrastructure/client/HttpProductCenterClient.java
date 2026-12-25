package com.acme.trade.order.infrastructure.client;

import com.acme.trade.order.domain.port.ProductCatalogVerifier;
import com.acme.trade.shared.context.AppContext;
import com.acme.trade.shared.error.BusinessException;
import com.acme.trade.shared.error.TradeErrorCode;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.MediaType;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.HttpStatusCodeException;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 商品中心 HTTP 客户端：下单前目录强校验（P-006/P-007/P-008）。
 *
 * <p>风格对齐 payment-service 的 HttpOrderCenterClient：RestClient + SimpleClientHttpRequestFactory
 * 超时、透传 X-App-Id/X-Tenant-Id，并携带内部共享密钥 X-Internal-Secret。</p>
 *
 * <p>失败策略为 fail-closed：4xx 尽量还原商品中心错误码并抛对应 {@link BusinessException}；
 * 5xx / 连接失败 / 超时统一映射为 {@link TradeErrorCode#DEPENDENCY_UNAVAILABLE}，
 * 即核验依赖不可用时不得创建目录订单。</p>
 */
@Component
public class HttpProductCenterClient implements ProductCatalogVerifier {

    private static final Logger log = LoggerFactory.getLogger(HttpProductCenterClient.class);
    private static final ObjectMapper OBJECT_MAPPER = new ObjectMapper();
    private static final String DEFAULT_CHANNEL = "WEB";

    private final RestClient restClient;
    private final String internalSecret;

    public HttpProductCenterClient(
            @Value("${trade.product-center.base-url:http://product-service:8083}") String baseUrl,
            @Value("${trade.product-center.connect-timeout-ms:2000}") int connectTimeoutMs,
            @Value("${trade.product-center.read-timeout-ms:5000}") int readTimeoutMs,
            @Value("${trade.internal.secret:${trade.internal.shared-secret:dev-internal-secret-change-me}}")
            String internalSecret) {
        SimpleClientHttpRequestFactory requestFactory = new SimpleClientHttpRequestFactory();
        requestFactory.setConnectTimeout(connectTimeoutMs);
        requestFactory.setReadTimeout(readTimeoutMs);
        this.restClient = RestClient.builder()
                .baseUrl(baseUrl)
                .requestFactory(requestFactory)
                .build();
        this.internalSecret = internalSecret == null ? "" : internalSecret;
    }

    @Override
    public VerifyResult verify(AppContext context, VerifyQuery query) {
        String channelCode = (query.channelCode() == null || query.channelCode().isBlank())
                ? DEFAULT_CHANNEL : query.channelCode().trim();

        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("appId", context.appId());
        payload.put("tenantId", context.tenantId());
        payload.put("channelCode", channelCode);
        if (query.quoteId() != null && !query.quoteId().isBlank()) {
            payload.put("quoteId", query.quoteId().trim());
        }
        payload.put("items", query.items().stream().map(item -> {
            Map<String, Object> line = new LinkedHashMap<>();
            line.put("skuId", item.skuId());
            if (item.productId() != null && !item.productId().isBlank()) {
                line.put("productId", item.productId());
            }
            line.put("quantity", item.quantity());
            line.put("unitAmount", item.unitAmount());
            line.put("totalAmount", item.totalAmount());
            return line;
        }).toList());

        try {
            String raw = restClient.post()
                    .uri("/internal/v1/catalog/verify-items")
                    .contentType(MediaType.APPLICATION_JSON)
                    .accept(MediaType.APPLICATION_JSON)
                    .header("X-App-Id", context.appId())
                    .header("X-Tenant-Id", context.tenantId())
                    .header("X-Internal-Secret", internalSecret)
                    .body(payload)
                    .retrieve()
                    .body(String.class);
            String currency = null;
            int itemCount = query.items().size();
            if (raw != null && !raw.isBlank()) {
                JsonNode node = OBJECT_MAPPER.readTree(raw);
                JsonNode currencyNode = node.get("currency");
                if (currencyNode != null && !currencyNode.isNull()) {
                    currency = currencyNode.asText();
                }
                JsonNode itemsNode = node.get("items");
                if (itemsNode != null && itemsNode.isArray()) {
                    itemCount = itemsNode.size();
                }
            }
            return new VerifyResult(true, currency, itemCount);
        } catch (HttpStatusCodeException e) {
            String responseBody = e.getResponseBodyAsString();
            if (e.getStatusCode().is4xxClientError()) {
                String remoteCode = null;
                String remoteMessage = null;
                try {
                    JsonNode node = OBJECT_MAPPER.readTree(responseBody);
                    JsonNode codeNode = node.get("code");
                    if (codeNode != null && !codeNode.isNull()) {
                        remoteCode = codeNode.asText();
                    }
                    JsonNode messageNode = node.get("message");
                    if (messageNode != null && !messageNode.isNull()) {
                        remoteMessage = messageNode.asText();
                    }
                } catch (Exception parseError) {
                    log.debug("解析商品中心错误体失败 body={}", responseBody, parseError);
                }
                TradeErrorCode mapped = resolveErrorCode(remoteCode);
                String message = "商品中心目录核验拒绝"
                        + (remoteMessage != null && !remoteMessage.isBlank() ? ": " + remoteMessage : "");
                log.warn("目录核验被商品中心拒绝 status={} code={} message={}",
                        e.getStatusCode(), remoteCode, remoteMessage);
                if (mapped != null) {
                    throw new BusinessException(mapped, message);
                }
                throw new BusinessException(TradeErrorCode.VALIDATION_ERROR, message);
            }
            log.error("商品中心核验返回服务端错误 status={} body={}", e.getStatusCode(), responseBody);
            throw new BusinessException(TradeErrorCode.DEPENDENCY_UNAVAILABLE,
                    "商品中心核验服务暂不可用: HTTP " + e.getStatusCode().value());
        } catch (RestClientException e) {
            log.error("调用商品中心目录核验失败（连接/超时/解析）", e);
            throw new BusinessException(TradeErrorCode.DEPENDENCY_UNAVAILABLE,
                    "商品中心核验依赖不可用: " + e.getMessage());
        } catch (Exception e) {
            // 响应解析等未预期异常同样 fail-closed，避免核验被绕过。
            log.error("商品中心目录核验发生未预期异常", e);
            throw new BusinessException(TradeErrorCode.DEPENDENCY_UNAVAILABLE,
                    "商品中心核验失败: " + e.getMessage());
        }
    }

    private static TradeErrorCode resolveErrorCode(String code) {
        if (code == null || code.isBlank()) {
            return null;
        }
        for (TradeErrorCode errorCode : TradeErrorCode.values()) {
            if (errorCode.code().equals(code.trim())) {
                return errorCode;
            }
        }
        return null;
    }
}
