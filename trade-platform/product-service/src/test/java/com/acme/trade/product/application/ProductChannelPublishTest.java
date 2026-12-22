package com.acme.trade.product.application;

import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.net.http.HttpClient;
import java.time.Duration;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.http.client.ClientHttpResponse;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.web.client.ResponseErrorHandler;

/**
 * 渠道级发布状态、发布后禁改与授权失效禁止报价的端到端测试。
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@ActiveProfiles("test")
class ProductChannelPublishTest {

    // 类级随机身份：本类与其它 E2E 类共享同一个 H2 内存库（DB_CLOSE_DELAY=-1）且用例提交后不回滚，
    // 使用独立 app/租户，避免 ProductCenterFlowTest 等残留的已发布渠道规则污染本类报价断言。
    private static final String APP_ID = UUID.randomUUID().toString();
    private static final String TENANT_ID = UUID.randomUUID().toString();

    private static final ObjectMapper JSON = new ObjectMapper();

    @Autowired
    private TestRestTemplate rest;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @BeforeEach
    void setUp() {
        HttpClient httpClient = HttpClient.newBuilder()
                .version(HttpClient.Version.HTTP_1_1)
                .connectTimeout(Duration.ofSeconds(5))
                .build();
        rest.getRestTemplate().setRequestFactory(new JdkClientHttpRequestFactory(httpClient));
        rest.getRestTemplate().setErrorHandler(new ResponseErrorHandler() {
            @Override
            public boolean hasError(ClientHttpResponse response) {
                return false;
            }

            @Override
            public void handleError(ClientHttpResponse response) {
                // 由用例自行断言状态码
            }
        });
    }

    @Test
    void channelPublishControlsVisibilityAndOffShelfClosesAllChannels() {
        String suf = uniqueSuffix();
        Fixture fx = createPublishedProduct(suf, "[\"WEB\",\"WEB\"]");

        // 重复渠道只落一条当前状态。
        assertThat(channelStateRows(fx.productId())).isEqualTo(1);

        assertThat(channelContains("WEB", fx.productId())).isTrue();
        assertThat(channelContains("APP", fx.productId())).isFalse();

        expectStatus(post("/api/v1/products/" + fx.productId() + "/off-shelf", "{}"), 200);
        assertThat(channelContains("WEB", fx.productId())).isFalse();
        assertThat(publishedStateRows(fx.productId())).isZero();

        // 下架后重新发布同一渠道：复用原状态行，不新增重复状态。
        expectStatus(post("/api/v1/products/" + fx.productId() + "/publish", "{\"channelCodes\":[\"WEB\"]}"), 200);
        assertThat(channelStateRows(fx.productId())).isEqualTo(1);
        assertThat(publishedStateRows(fx.productId())).isEqualTo(1);
        assertThat(channelContains("WEB", fx.productId())).isTrue();
    }

    @Test
    void publishedProductAndItsSkuCannotBeModifiedDirectly() {
        String suf = uniqueSuffix();
        Fixture fx = createPublishedProduct(suf, "[\"WEB\"]");

        ResponseEntity<String> updateProduct = put("/api/v1/products/" + fx.productId(),
                "{\"name\":\"发布后改名-" + suf + "\"}");
        expectStatus(updateProduct, 409);
        assertThat(body(updateProduct).path("bizCode").asText()).isEqualTo("PRODUCT_STATE_INVALID");

        ResponseEntity<String> updateSku = put("/api/v1/skus/" + fx.skuId(),
                "{\"skuName\":\"发布后改SKU-" + suf + "\"}");
        expectStatus(updateSku, 409);
        assertThat(body(updateSku).path("bizCode").asText()).isEqualTo("PRODUCT_STATE_INVALID");

        ResponseEntity<String> detail = get("/api/v1/products/" + fx.productId());
        expectStatus(detail, 200);
        assertThat(body(detail).path("name").asText()).startsWith("渠道商品-");
    }

    @Test
    void revokingGrantBlocksQuotingWhileOwnProductStaysSellableByDefault() {
        String suf = uniqueSuffix();
        Fixture fx = createPublishedProduct(suf, "[\"WEB\"]");
        String quoteBody = quoteBody(fx);

        // 无授权记录：自有商品默认可售。
        expectStatus(post("/api/v1/prices/quote", quoteBody), 201);

        String grantJson = "{"
                + "\"productId\":\"" + fx.productId() + "\","
                + "\"channelCode\":\"WEB\","
                + "\"appId\":\"" + APP_ID + "\","
                + "\"permissionType\":\"SELL\"}";
        ResponseEntity<String> grantResp = post("/api/v1/product-grants", grantJson);
        expectStatus(grantResp, 201);
        String grantId = body(grantResp).path("grantId").asText();
        expectStatus(post("/api/v1/prices/quote", quoteBody), 201);

        // 授权全部撤销后，同一渠道不再允许报价。
        expectStatus(post("/api/v1/product-grants/" + grantId + "/revoke", "{}"), 200);

        ResponseEntity<String> denied = post("/api/v1/prices/quote", quoteBody);
        expectStatus(denied, 403);
        assertThat(body(denied).path("bizCode").asText()).isEqualTo("PRODUCT_NOT_AUTHORIZED");
    }

    // ============================ 辅助：构造已发布商品 ============================

    private Fixture createPublishedProduct(String suf, String channelCodesJson) {
        String categoryJson = "{"
                + "\"categoryCode\":\"CAT-CH-" + suf + "\","
                + "\"categoryName\":\"渠道类目-" + suf + "\"}";
        ResponseEntity<String> category = post("/api/v1/categories", categoryJson);
        expectStatus(category, 201);
        String categoryId = body(category).path("categoryId").asText();

        String productJson = "{"
                + "\"name\":\"渠道商品-" + suf + "\","
                + "\"categoryId\":\"" + categoryId + "\","
                + "\"productType\":\"PHYSICAL\"}";
        ResponseEntity<String> product = exchange("/api/v1/products", HttpMethod.POST,
                productJson, "IDEM-CH-" + suf);
        expectStatus(product, 201);
        String productId = body(product).path("productId").asText();

        String skuJson = "{"
                + "\"skuCode\":\"SKU-CH-" + suf + "\","
                + "\"skuName\":\"渠道SKU-" + suf + "\"}";
        ResponseEntity<String> sku = post("/api/v1/products/" + productId + "/skus", skuJson);
        expectStatus(sku, 201);
        String skuId = body(sku).path("skuId").asText();

        String priceListCode = "LST-CH-" + suf;
        String priceListJson = "{"
                + "\"priceListCode\":\"" + priceListCode + "\","
                + "\"name\":\"渠道价表-" + suf + "\","
                + "\"currency\":\"CNY\","
                + "\"channelCode\":\"WEB\","
                + "\"status\":\"ACTIVE\"}";
        ResponseEntity<String> priceList = post("/api/v1/price-lists", priceListJson);
        expectStatus(priceList, 201);
        String priceListId = body(priceList).path("priceListId").asText();

        String priceJson = "{\"skuId\":\"" + skuId + "\",\"basePrice\":5000,\"salePrice\":5000}";
        expectStatus(post("/api/v1/price-lists/" + priceListId + "/prices", priceJson), 201);

        expectStatus(post("/api/v1/products/" + productId + "/submit-review", "{}"), 200);
        expectStatus(post("/api/v1/products/" + productId + "/approve", "{}"), 200);
        expectStatus(post("/api/v1/products/" + productId + "/publish",
                "{\"channelCodes\":" + channelCodesJson + "}"), 200);

        return new Fixture(productId, skuId, priceListCode);
    }

    private String quoteBody(Fixture fx) {
        return "{"
                + "\"channelCode\":\"WEB\","
                + "\"priceListCode\":\"" + fx.priceListCode() + "\","
                + "\"items\":[{\"skuId\":\"" + fx.skuId() + "\",\"quantity\":1}]}";
    }

    private int channelStateRows(String productId) {
        Integer count = jdbcTemplate.queryForObject("""
                SELECT COUNT(*) FROM product_channel_publish_state
                 WHERE app_id = ? AND tenant_id = ? AND product_id = ?
                """, Integer.class, APP_ID, TENANT_ID, productId);
        return count == null ? 0 : count;
    }

    private int publishedStateRows(String productId) {
        Integer count = jdbcTemplate.queryForObject("""
                SELECT COUNT(*) FROM product_channel_publish_state
                 WHERE app_id = ? AND tenant_id = ? AND product_id = ? AND status = 'PUBLISHED'
                """, Integer.class, APP_ID, TENANT_ID, productId);
        return count == null ? 0 : count;
    }

    private boolean channelContains(String channelCode, String productId) {
        ResponseEntity<String> resp =
                get("/api/v1/channel/products?channelCode=" + channelCode + "&appId=" + APP_ID);
        expectStatus(resp, 200);
        for (JsonNode node : body(resp)) {
            if (productId.equals(node.path("productId").asText())) {
                return true;
            }
        }
        return false;
    }

    private record Fixture(String productId, String skuId, String priceListCode) {
    }

    private static String uniqueSuffix() {
        return Long.toHexString(System.nanoTime());
    }

    // ============================ HTTP 辅助 ============================

    private ResponseEntity<String> exchange(String path, HttpMethod method,
                                            String jsonBody, String idempotencyKey) {
        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(MediaType.APPLICATION_JSON);
        headers.set("X-App-Id", APP_ID);
        headers.set("X-Tenant-Id", TENANT_ID);
        if (idempotencyKey != null) {
            headers.set("Idempotency-Key", idempotencyKey);
        }
        return rest.exchange(path, method, new HttpEntity<>(jsonBody, headers), String.class);
    }

    private ResponseEntity<String> post(String path, String jsonBody) {
        return exchange(path, HttpMethod.POST, jsonBody, null);
    }

    private ResponseEntity<String> put(String path, String jsonBody) {
        return exchange(path, HttpMethod.PUT, jsonBody, null);
    }

    private ResponseEntity<String> get(String path) {
        return exchange(path, HttpMethod.GET, null, null);
    }

    private static void expectStatus(ResponseEntity<String> response, int expected) {
        assertThat(response.getStatusCode().value())
                .as("期望 HTTP %s，实际 %s；响应体=%s",
                        expected, response.getStatusCode().value(), response.getBody())
                .isEqualTo(expected);
    }

    private static JsonNode body(ResponseEntity<String> response) {
        try {
            return JSON.readTree(response.getBody() == null ? "" : response.getBody());
        } catch (Exception e) {
            throw new AssertionError("响应体不是合法 JSON: " + response.getBody(), e);
        }
    }
}
