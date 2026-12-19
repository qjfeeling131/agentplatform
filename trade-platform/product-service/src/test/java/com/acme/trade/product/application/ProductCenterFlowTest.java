package com.acme.trade.product.application;

import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.net.http.HttpClient;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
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
 * 商品中心端到端流程测试（H2 + 随机端口）。
 *
 * <p>单个大流程覆盖任务 J 的 11 组场景：类目防环、商品幂等创建/重放/复用冲突、
 * SKU 唯一约束与乐观锁更新、价格表/价格、阶梯规则校验/发布/冲突、未配价商品发布拦截、
 * 主商品发布、报价两档金额、报价持久化读取、渠道授权与渠道商品、下架与重复下架 409。
 * 另含缺少上下文头返回 401 的独立用例。</p>
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@ActiveProfiles("test")
class ProductCenterFlowTest {

    private static final String APP_ID = "c7b0e833-8206-55db-8c0f-93057db3415c";
    private static final String TENANT_ID = "00000000-0000-0000-0000-000000000001";
    private static final String OTHER_APP_ID = "b2b00000-0000-0000-0000-000000000002";
    private static final String OTHER_TENANT_ID = "00000000-0000-0000-0000-000000000002";

    /** 每次测试运行唯一后缀，避免 H2 库内重跑/同库多方法的唯一键冲突。 */
    private static final String SUF = Long.toHexString(System.nanoTime());

    private static final ObjectMapper JSON = new ObjectMapper();

    @Autowired
    private TestRestTemplate rest;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @BeforeEach
    void setUp() {
        // 默认 SimpleClientHttpRequestFactory 基于 HttpURLConnection：带请求体的 POST 收到 401 时，
        // 会因固定长度流式发送无法在“认证重试”中重放请求，直接在客户端抛
        // HttpRetryException(cannot retry due to server authentication, in streaming mode)，
        // 导致 missingContextHeadersReturns401 连读状态码都失败。改用 JDK 内置 HttpClient 适配工厂，
        // 服务端 401 语义与本类全部断言保持不变。
        HttpClient httpClient = HttpClient.newBuilder()
                .version(HttpClient.Version.HTTP_1_1)
                .connectTimeout(Duration.ofSeconds(5))
                .build();
        rest.getRestTemplate().setRequestFactory(new JdkClientHttpRequestFactory(httpClient));
        // 让 4xx/5xx 正常返回 ResponseEntity，由用例自行断言状态码。
        rest.getRestTemplate().setErrorHandler(new ResponseErrorHandler() {
            @Override
            public boolean hasError(ClientHttpResponse response) {
                return false;
            }

            @Override
            public void handleError(ClientHttpResponse response) {
                // no-op
            }
        });
    }

    // ============================ 主流程 ============================

    @Test
    void fullProductCenterFlow() throws Exception {
        // ---------- a. 类目创建 + 自引用防环 ----------
        String categoryJson = "{"
                + "\"categoryCode\":\"CAT-" + SUF + "\","
                + "\"categoryName\":\"集成测试类目\","
                + "\"sortOrder\":1}";
        ResponseEntity<String> catResp = post("/api/v1/categories", categoryJson);
        expectStatus(catResp, 201);
        String categoryId = body(catResp).path("categoryId").asText();
        assertThat(categoryId).isNotBlank();

        String subCategoryJson = "{"
                + "\"categoryCode\":\"CAT-S-" + SUF + "\","
                + "\"categoryName\":\"集成子类目\","
                + "\"parentId\":\"" + categoryId + "\","
                + "\"sortOrder\":2}";
        ResponseEntity<String> subResp = post("/api/v1/categories", subCategoryJson);
        expectStatus(subResp, 201);
        String subCategoryId = body(subResp).path("categoryId").asText();
        assertThat(subCategoryId).isNotBlank();

        String cycleJson = "{\"parentId\":\"" + subCategoryId + "\",\"categoryName\":\"循环改名\"}";
        ResponseEntity<String> cycleResp = put("/api/v1/categories/" + subCategoryId, cycleJson);
        expectStatus(cycleResp, 400);
        assertThat(body(cycleResp).path("bizCode").asText()).isEqualTo("CATEGORY_CYCLE_DETECTED");

        // ---------- b. 商品创建（原始字符串 + 幂等键）+ 详情 + 搜索 ----------
        String productJson = "{"
                + "\"name\":\"流程商品-" + SUF + "\","
                + "\"description\":\"端到端流程测试商品\","
                + "\"categoryId\":\"" + categoryId + "\","
                + "\"productType\":\"PHYSICAL\","
                + "\"brandName\":\"Acme\"}";
        String idemKey = "IDEM-PRD-" + SUF;
        ResponseEntity<String> productResp =
                exchange("/api/v1/products", HttpMethod.POST, productJson, idemKey);
        expectStatus(productResp, 201);
        JsonNode productNode = body(productResp);
        String productId = productNode.path("productId").asText();
        assertThat(productId).isNotBlank();
        assertThat(productNode.path("status").asText()).isEqualTo("DRAFT");
        assertThat(productNode.path("categoryId").asText()).isEqualTo(categoryId);

        ResponseEntity<String> detailResp = get("/api/v1/products/" + productId);
        expectStatus(detailResp, 200);
        assertThat(body(detailResp).path("name").asText()).isEqualTo("流程商品-" + SUF);

        ResponseEntity<String> searchResp =
                get("/api/v1/products?keyword=" + SUF + "&status=DRAFT&page=0&size=20");
        expectStatus(searchResp, 200);
        JsonNode page = body(searchResp);
        assertThat(page.path("total").asLong()).isGreaterThanOrEqualTo(1);
        assertThat(containsProductId(page.path("items"), productId)).isTrue();

        // ---------- c. SKU 创建 / 唯一冲突 / 读取 / 乐观锁更新 ----------
        String skuJson = "{"
                + "\"skuCode\":\"SKU-" + SUF + "\","
                + "\"skuName\":\"规格SKU\","
                + "\"specs\":{\"颜色\":\"黑\",\"尺码\":\"M\"},"
                + "\"barcode\":\"690" + SUF + "\","
                + "\"weightGram\":120}";
        ResponseEntity<String> skuResp = post("/api/v1/products/" + productId + "/skus", skuJson);
        expectStatus(skuResp, 201);
        String skuId = body(skuResp).path("skuId").asText();
        assertThat(skuId).isNotBlank();

        ResponseEntity<String> dupSkuResp =
                post("/api/v1/products/" + productId + "/skus", skuJson);
        expectStatus(dupSkuResp, 409);
        assertThat(body(dupSkuResp).path("bizCode").asText()).isEqualTo("SKU_CODE_DUPLICATED");

        ResponseEntity<String> skuGetResp = get("/api/v1/skus/" + skuId);
        expectStatus(skuGetResp, 200);
        assertThat(body(skuGetResp).path("specs").path("颜色").asText()).isEqualTo("黑");

        String skuUpdateJson = "{"
                + "\"skuName\":\"改名SKU\","
                + "\"specs\":{\"颜色\":\"白\"},"
                + "\"version\":0}";
        ResponseEntity<String> skuUpdResp = put("/api/v1/skus/" + skuId, skuUpdateJson);
        expectStatus(skuUpdResp, 200);
        JsonNode updatedSku = body(skuUpdResp);
        assertThat(updatedSku.path("skuName").asText()).isEqualTo("改名SKU");
        assertThat(updatedSku.path("specs").path("颜色").asText()).isEqualTo("白");
        assertThat(updatedSku.path("version").asLong()).isEqualTo(1L);

        // ---------- d. 价格表 + 正价 + 负价拒绝 ----------
        String priceListJson = "{"
                + "\"priceListCode\":\"LST-" + SUF + "\","
                + "\"name\":\"测试价表\","
                + "\"currency\":\"CNY\","
                + "\"channelCode\":\"WEB\","
                + "\"status\":\"ACTIVE\"}";
        ResponseEntity<String> listResp = post("/api/v1/price-lists", priceListJson);
        expectStatus(listResp, 201);
        String priceListId = body(listResp).path("priceListId").asText();
        assertThat(priceListId).isNotBlank();

        String priceJson = "{"
                + "\"skuId\":\"" + skuId + "\","
                + "\"basePrice\":10000,"
                + "\"listPrice\":12900,"
                + "\"salePrice\":10000}";
        ResponseEntity<String> priceResp =
                post("/api/v1/price-lists/" + priceListId + "/prices", priceJson);
        expectStatus(priceResp, 201);

        String negativePriceJson = "{\"skuId\":\"" + skuId + "\",\"basePrice\":-1}";
        ResponseEntity<String> negResp =
                post("/api/v1/price-lists/" + priceListId + "/prices", negativePriceJson);
        expectStatus(negResp, 400);
        assertThat(body(negResp).path("bizCode").asText())
                .isIn("PRICE_RULE_INVALID", "VALIDATION_ERROR");

        // ---------- e. 阶梯规则 A：创建 → 校验 → 发布 → 版本 ----------
        String ruleAJson = "{"
                + "\"ruleCode\":\"RUL-A-" + SUF + "\","
                + "\"name\":\"阶梯A\","
                + "\"ruleType\":\"LADDER\","
                + "\"priority\":100,"
                + "\"conditions\":{\"channelCode\":\"WEB\"},"
                + "\"tiers\":["
                + "{\"minQty\":1,\"maxQty\":10,\"calculationType\":\"FIXED_PRICE\",\"price\":10000},"
                + "{\"minQty\":10,\"maxQty\":null,\"calculationType\":\"FIXED_PRICE\",\"price\":9000}"
                + "]}";
        ResponseEntity<String> ruleAResp = post("/api/v1/price-rules", ruleAJson);
        expectStatus(ruleAResp, 201);
        String ruleIdA = body(ruleAResp).path("ruleId").asText();
        assertThat(ruleIdA).isNotBlank();
        assertThat(body(ruleAResp).path("status").asText()).isEqualTo("DRAFT");

        ResponseEntity<String> validateAResp =
                post("/api/v1/price-rules/" + ruleIdA + "/validate", "{}");
        expectStatus(validateAResp, 200);
        assertThat(body(validateAResp).path("valid").asBoolean()).isTrue();

        ResponseEntity<String> publishAResp =
                post("/api/v1/price-rules/" + ruleIdA + "/publish", "{}");
        expectStatus(publishAResp, 200);
        assertThat(body(publishAResp).path("status").asText()).isEqualTo("PUBLISHED");

        ResponseEntity<String> versionsResp =
                get("/api/v1/price-rules/" + ruleIdA + "/versions");
        expectStatus(versionsResp, 200);
        assertThat(body(versionsResp).isArray()).isTrue();
        assertThat(body(versionsResp).size()).isGreaterThanOrEqualTo(1);

        // ---------- f. 冲突规则 B：发布必须 409 PRICE_RULE_CONFLICT ----------
        String ruleBJson = "{"
                + "\"ruleCode\":\"RUL-B-" + SUF + "\","
                + "\"name\":\"冲突规则B\","
                + "\"ruleType\":\"LADDER\","
                + "\"priority\":100,"
                + "\"conditions\":{\"channelCode\":\"WEB\"},"
                + "\"tiers\":["
                + "{\"minQty\":5,\"maxQty\":20,\"calculationType\":\"FIXED_PRICE\",\"price\":9500}"
                + "]}";
        ResponseEntity<String> ruleBResp = post("/api/v1/price-rules", ruleBJson);
        expectStatus(ruleBResp, 201);
        String ruleIdB = body(ruleBResp).path("ruleId").asText();

        ResponseEntity<String> publishBResp =
                post("/api/v1/price-rules/" + ruleIdB + "/publish", "{}");
        expectStatus(publishBResp, 409);
        assertThat(body(publishBResp).path("bizCode").asText())
                .isEqualTo("PRICE_RULE_CONFLICT");

        // ---------- g. 发布前置校验：缺类目独立拦截，有类目/SKU 但未配价仍 422 ----------
        String product2Json = "{\"name\":\"缺类目商品-" + SUF + "\"}";
        ResponseEntity<String> product2Resp =
                exchange("/api/v1/products", HttpMethod.POST, product2Json, "IDEM-P2-" + SUF);
        expectStatus(product2Resp, 201);
        String productId2 = body(product2Resp).path("productId").asText();

        expectStatus(post("/api/v1/products/" + productId2 + "/submit-review", "{}"), 200);
        expectStatus(post("/api/v1/products/" + productId2 + "/approve", "{}"), 200);
        ResponseEntity<String> noCategoryPublish =
                post("/api/v1/products/" + productId2 + "/publish", "{}");
        expectStatus(noCategoryPublish, 404);
        assertThat(body(noCategoryPublish).path("bizCode").asText()).isEqualTo("CATEGORY_NOT_FOUND");

        ResponseEntity<String> product2After = get("/api/v1/products/" + productId2);
        expectStatus(product2After, 200);
        assertThat(body(product2After).path("status").asText()).isEqualTo("APPROVED");

        String product3Json = "{"
                + "\"name\":\"未配价商品-" + SUF + "\","
                + "\"categoryId\":\"" + categoryId + "\","
                + "\"skus\":[{\"skuCode\":\"SKU3-" + SUF + "\",\"skuName\":\"未配价SKU\"}]}";
        ResponseEntity<String> product3Resp =
                exchange("/api/v1/products", HttpMethod.POST, product3Json, "IDEM-P3-" + SUF);
        expectStatus(product3Resp, 201);
        String productId3 = body(product3Resp).path("productId").asText();
        expectStatus(post("/api/v1/products/" + productId3 + "/submit-review", "{}"), 200);
        expectStatus(post("/api/v1/products/" + productId3 + "/approve", "{}"), 200);
        ResponseEntity<String> badPublish =
                post("/api/v1/products/" + productId3 + "/publish", "{}");
        expectStatus(badPublish, 422);
        assertThat(body(badPublish).path("bizCode").asText()).isEqualTo("PRICE_NOT_CONFIGURED");

        // ---------- h. 主商品生命周期：提交 → 审批 → 发布 ----------
        expectStatus(post("/api/v1/products/" + productId + "/submit-review", "{}"), 200);
        expectStatus(post("/api/v1/products/" + productId + "/approve", "{}"), 200);
        expectStatus(post("/api/v1/products/" + productId + "/publish",
                "{\"channelCodes\":[\"WEB\",\"APP\",\"WEB\"]}"), 200);
        ResponseEntity<String> publishedDetail = get("/api/v1/products/" + productId);
        expectStatus(publishedDetail, 200);
        assertThat(body(publishedDetail).path("status").asText()).isEqualTo("PUBLISHED");

        // 同一商品在同一渠道只有一条有效状态；重复渠道输入按幂等去重。
        assertThat(countPublishStates(productId, "PUBLISHED")).isEqualTo(2);
        assertThat(countPublishRecords(productId, "publish")).isEqualTo(2);

        // 已发布商品与 SKU 禁止原地修改，必须下架后走新版本。
        ResponseEntity<String> editPublished =
                put("/api/v1/products/" + productId, "{\"name\":\"发布后改名\",\"version\":1}");
        expectStatus(editPublished, 409);
        assertThat(body(editPublished).path("bizCode").asText()).isEqualTo("PRODUCT_STATE_INVALID");
        ResponseEntity<String> editPublishedSku =
                put("/api/v1/skus/" + skuId, "{\"skuName\":\"发布后改SKU\",\"version\":1}");
        expectStatus(editPublishedSku, 409);
        assertThat(body(editPublishedSku).path("bizCode").asText()).isEqualTo("PRODUCT_STATE_INVALID");

        // ---------- i. 报价 qty=1：命中低价档（10000） ----------
        String quote1Json = "{"
                + "\"channelCode\":\"WEB\","
                + "\"priceListCode\":\"LST-" + SUF + "\","
                + "\"items\":[{\"skuId\":\"" + skuId + "\",\"quantity\":1}]}";
        ResponseEntity<String> quote1Resp = post("/api/v1/prices/quote", quote1Json);
        expectStatus(quote1Resp, 201);
        JsonNode quote1 = body(quote1Resp);
        String quoteId = quote1.path("quoteId").asText();
        assertThat(quoteId).isNotBlank();
        assertThat(quote1.path("expiresAt").asText()).isNotBlank();
        assertThat(quote1.path("currency").asText()).isEqualTo("CNY");
        assertThat(quote1.path("appliedRules").isArray()).isTrue();
        assertThat(quote1.path("appliedRules").size()).isEqualTo(1);
        assertThat(quote1.path("appliedRules").get(0).path("ruleCode").asText())
                .isEqualTo("RUL-A-" + SUF);
        JsonNode quote1Item = quote1.path("items").get(0);
        assertThat(quote1Item.path("finalUnitPrice").asLong()).isEqualTo(10000L);
        assertThat(quote1.path("totalAmount").asLong()).isEqualTo(10000L);
        assertThat(quote1.path("discountAmount").asLong()).isZero();
        assertThat(quote1.path("payableAmount").asLong()).isEqualTo(10000L);

        // qty=10：命中 [10,∞) 档，单价 9000，总额 90000，优惠展示 10000，应付 90000。
        String quote10Json = "{"
                + "\"channelCode\":\"WEB\","
                + "\"priceListCode\":\"LST-" + SUF + "\","
                + "\"items\":[{\"skuId\":\"" + skuId + "\",\"quantity\":10}]}";
        ResponseEntity<String> quote10Resp = post("/api/v1/prices/quote", quote10Json);
        expectStatus(quote10Resp, 201);
        JsonNode quote10 = body(quote10Resp);
        JsonNode quote10Item = quote10.path("items").get(0);
        assertThat(quote10Item.path("finalUnitPrice").asLong()).isEqualTo(9000L);
        assertThat(quote10Item.path("totalAmount").asLong()).isEqualTo(90000L);
        assertThat(quote10Item.path("discountAmount").asLong()).isEqualTo(10000L);
        assertThat(quote10.path("totalAmount").asLong()).isEqualTo(90000L);
        assertThat(quote10.path("discountAmount").asLong()).isEqualTo(10000L);
        assertThat(quote10.path("payableAmount").asLong()).isEqualTo(90000L);
        assertThat(quote10.path("appliedRules").get(0).path("tierMinQty").asLong()).isEqualTo(10L);

        // ---------- j. 报价持久化读取 ----------
        ResponseEntity<String> quoteGetResp = get("/api/v1/prices/quotes/" + quoteId);
        expectStatus(quoteGetResp, 200);
        assertThat(body(quoteGetResp).path("quoteId").asText()).isEqualTo(quoteId);
        assertThat(body(quoteGetResp).path("items").size()).isEqualTo(1);

        // ---------- k. 渠道授权 + 列表命中 ----------
        String grantJson = "{"
                + "\"productId\":\"" + productId + "\","
                + "\"channelCode\":\"WEB\","
                + "\"appId\":\"" + APP_ID + "\","
                + "\"permissionType\":\"SELL\"}";
        ResponseEntity<String> grantResp = post("/api/v1/product-grants", grantJson);
        expectStatus(grantResp, 201);
        JsonNode grant = body(grantResp);
        String grantId = grant.path("grantId").asText();
        assertThat(grantId).isNotBlank();
        assertThat(grant.path("status").asText()).isEqualTo("ACTIVE");

        ResponseEntity<String> grantListResp =
                get("/api/v1/product-grants?channelCode=WEB&productId=" + productId);
        expectStatus(grantListResp, 200);
        assertThat(grantListResp.getBody()).isNotNull();
        assertThat(containsGrantId(body(grantListResp), grantId)).isTrue();

        // ---------- l. 渠道商品数组包含主商品 ----------
        ResponseEntity<String> channelResp =
                get("/api/v1/channel/products?channelCode=WEB&appId=" + APP_ID);
        expectStatus(channelResp, 200);
        assertThat(body(channelResp).isArray()).isTrue();
        assertThat(containsProductId(body(channelResp), productId)).isTrue();

        ResponseEntity<String> crossTenantChannel = getAs(APP_ID, OTHER_TENANT_ID,
                "/api/v1/channel/products?channelCode=WEB&appId=" + APP_ID);
        expectStatus(crossTenantChannel, 200);
        assertThat(containsProductId(body(crossTenantChannel), productId)).isFalse();

        ResponseEntity<String> unpublishedChannel =
                get("/api/v1/channel/products?channelCode=OTHER&appId=" + APP_ID);
        expectStatus(unpublishedChannel, 200);
        assertThat(containsProductId(body(unpublishedChannel), productId)).isFalse();

        // 授权撤销后，同渠道报价必须被拒绝。
        expectStatus(post("/api/v1/product-grants/" + grantId + "/revoke", "{}"), 200);
        ResponseEntity<String> quoteAfterRevoke = post("/api/v1/prices/quote", quote1Json);
        expectStatus(quoteAfterRevoke, 403);
        assertThat(body(quoteAfterRevoke).path("bizCode").asText())
                .isEqualTo("PRODUCT_NOT_AUTHORIZED");

        // ---------- m. 下架：UNPUBLISHED，渠道不可见；重复下架 409 ----------
        ResponseEntity<String> offResp = post("/api/v1/products/" + productId + "/off-shelf", "{}");
        expectStatus(offResp, 200);
        assertThat(body(offResp).path("status").asText()).isEqualTo("UNPUBLISHED");
        assertThat(countPublishStates(productId, "PUBLISHED")).isZero();
        assertThat(countPublishStates(productId, "OFF_SHELF")).isEqualTo(2);

        ResponseEntity<String> channelAfterOff =
                get("/api/v1/channel/products?channelCode=WEB&appId=" + APP_ID);
        expectStatus(channelAfterOff, 200);
        assertThat(containsProductId(body(channelAfterOff), productId)).isFalse();

        ResponseEntity<String> offAgainResp =
                post("/api/v1/products/" + productId + "/off-shelf", "{}");
        expectStatus(offAgainResp, 409);
        assertThat(body(offAgainResp).path("bizCode").asText())
                .isEqualTo("PRODUCT_STATE_INVALID");

        // 重新发布到 WEB 只更新原渠道状态，不新增第二条 WEB 记录，APP 保持下架。
        expectStatus(post("/api/v1/products/" + productId + "/publish",
                "{\"channelCodes\":[\"WEB\"]}"), 200);
        assertThat(countPublishStates(productId, "PUBLISHED")).isEqualTo(1);
        assertThat(countPublishStates(productId, "OFF_SHELF")).isEqualTo(1);
        assertThat(countPublishRecords(productId, "publish")).isEqualTo(3);

        // ---------- n. 幂等重放：同 key 同体 → 同 productId；同 key 异体 → 409 ----------
        ResponseEntity<String> replayResp =
                exchange("/api/v1/products", HttpMethod.POST, productJson, idemKey);
        expectStatus(replayResp, 201);
        assertThat(body(replayResp).path("productId").asText()).isEqualTo(productId);

        String tamperedJson = productJson.replace("流程商品-" + SUF, "被篡改商品-" + SUF);
        ResponseEntity<String> reusedResp =
                exchange("/api/v1/products", HttpMethod.POST, tamperedJson, idemKey);
        expectStatus(reusedResp, 409);
        assertThat(body(reusedResp).path("bizCode").asText())
                .isEqualTo("IDEMPOTENCY_KEY_REUSED");
    }

    // ============================ 独立用例 ============================

    @Test
    void missingContextHeadersReturns401() {
        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(MediaType.APPLICATION_JSON);
        headers.set("Idempotency-Key", "IDEM-NO-CONTEXT-" + SUF);
        HttpEntity<String> entity =
                new HttpEntity<>("{\"name\":\"缺少上下文\"}", headers);

        ResponseEntity<String> resp =
                rest.exchange("/api/v1/products", HttpMethod.POST, entity, String.class);

        assertThat(resp.getStatusCode().value()).isEqualTo(401);
        assertThat(body(resp).path("bizCode").asText()).isEqualTo("APP_CONTEXT_MISSING");
    }

    // ============================ M7：越权隔离 / 乐观锁并发 / 幂等冲突 ============================

    @Test
    void crossAppAndCrossTenantAccessShouldBeIsolated() {
        // 原始上下文 APP_ID / TENANT_ID 下创建商品。
        String createJson = "{\"name\":\"隔离商品-" + SUF + "\",\"productType\":\"PHYSICAL\"}";
        ResponseEntity<String> created =
                exchange("/api/v1/products", HttpMethod.POST, createJson, "IDEM-ISO-" + SUF);
        expectStatus(created, 201);
        String productId = body(created).path("productId").asText();

        // 不同 App、相同租户：读、改、状态动作、列表均不可触及该商品。
        ResponseEntity<String> getByOtherApp =
                getAs(OTHER_APP_ID, TENANT_ID, "/api/v1/products/" + productId);
        expectStatus(getByOtherApp, 404);
        assertThat(body(getByOtherApp).path("bizCode").asText()).isEqualTo("PRODUCT_NOT_FOUND");

        ResponseEntity<String> updateByOtherApp = exchangeAs(OTHER_APP_ID, TENANT_ID,
                "/api/v1/products/" + productId, HttpMethod.PUT,
                "{\"name\":\"越权改名\",\"version\":0}", null, null);
        expectStatus(updateByOtherApp, 404);
        assertThat(body(updateByOtherApp).path("bizCode").asText()).isEqualTo("PRODUCT_NOT_FOUND");

        ResponseEntity<String> transitionByOtherApp = exchangeAs(OTHER_APP_ID, TENANT_ID,
                "/api/v1/products/" + productId + "/submit-review", HttpMethod.POST, "{}", null, null);
        expectStatus(transitionByOtherApp, 404);
        assertThat(body(transitionByOtherApp).path("bizCode").asText()).isEqualTo("PRODUCT_NOT_FOUND");

        ResponseEntity<String> listByOtherApp = getAs(OTHER_APP_ID, TENANT_ID,
                "/api/v1/products?keyword=" + SUF + "&page=0&size=20");
        expectStatus(listByOtherApp, 200);
        assertThat(body(listByOtherApp).path("total").asLong()).isZero();

        // 相同 App、不同租户：同样按不存在处理。
        ResponseEntity<String> getByOtherTenant =
                getAs(APP_ID, OTHER_TENANT_ID, "/api/v1/products/" + productId);
        expectStatus(getByOtherTenant, 404);
        assertThat(body(getByOtherTenant).path("bizCode").asText()).isEqualTo("PRODUCT_NOT_FOUND");

        ResponseEntity<String> updateByOtherTenant = exchangeAs(APP_ID, OTHER_TENANT_ID,
                "/api/v1/products/" + productId, HttpMethod.PUT,
                "{\"name\":\"越权改名2\",\"version\":0}", null, null);
        expectStatus(updateByOtherTenant, 404);

        // 越权请求不得改动原上下文数据。
        ResponseEntity<String> original = get("/api/v1/products/" + productId);
        expectStatus(original, 200);
        assertThat(body(original).path("name").asText()).isEqualTo("隔离商品-" + SUF);
        assertThat(body(original).path("version").asLong()).isZero();
    }

    @Test
    void staleProductVersionUpdateShouldReturnConflict() {
        String createJson = "{\"name\":\"版本商品-" + SUF + "\"}";
        ResponseEntity<String> created =
                exchange("/api/v1/products", HttpMethod.POST, createJson, "IDEM-VER-" + SUF);
        expectStatus(created, 201);
        String productId = body(created).path("productId").asText();

        // version=0 更新成功，版本前进到 1。
        ResponseEntity<String> first = put("/api/v1/products/" + productId,
                "{\"name\":\"版本商品-V1\",\"version\":0}");
        expectStatus(first, 200);
        assertThat(body(first).path("version").asLong()).isEqualTo(1L);

        // 仍携带旧 version=0 的更新必须被乐观锁拒绝（T409002）。
        ResponseEntity<String> stale = put("/api/v1/products/" + productId,
                "{\"name\":\"版本商品-V2-STALE\",\"version\":0}");
        expectStatus(stale, 409);
        assertThat(body(stale).path("bizCode").asText()).isEqualTo("CONCURRENT_MODIFICATION");

        // 库内仍是第一次更新的结果与版本。
        ResponseEntity<String> after = get("/api/v1/products/" + productId);
        expectStatus(after, 200);
        assertThat(body(after).path("name").asText()).isEqualTo("版本商品-V1");
        assertThat(body(after).path("version").asLong()).isEqualTo(1L);

        // 请求体不带 version 时，If-Match 头等价承载期望版本：匹配成功前进到 2。
        ResponseEntity<String> ifMatchOk = exchangeWithIfMatch(
                "/api/v1/products/" + productId, "{\"name\":\"版本商品-V3\"}", "1");
        expectStatus(ifMatchOk, 200);
        assertThat(body(ifMatchOk).path("version").asLong()).isEqualTo(2L);

        // 旧 If-Match 值再次提交同样冲突。
        ResponseEntity<String> ifMatchStale = exchangeWithIfMatch(
                "/api/v1/products/" + productId, "{\"name\":\"版本商品-V4-STALE\"}", "1");
        expectStatus(ifMatchStale, 409);
        assertThat(body(ifMatchStale).path("bizCode").asText()).isEqualTo("CONCURRENT_MODIFICATION");
    }

    @Test
    void concurrentUpdatesWithSameBaseVersionExactlyOneWins() throws Exception {
        String createJson = "{\"name\":\"并发商品-" + SUF + "\"}";
        ResponseEntity<String> created =
                exchange("/api/v1/products", HttpMethod.POST, createJson, "IDEM-RACE-" + SUF);
        expectStatus(created, 201);
        String productId = body(created).path("productId").asText();

        int threads = 2;
        CountDownLatch ready = new CountDownLatch(threads);
        CountDownLatch start = new CountDownLatch(1);
        ExecutorService pool = Executors.newFixedThreadPool(threads);
        try {
            List<Future<ResponseEntity<String>>> futures = new ArrayList<>();
            for (int i = 0; i < threads; i++) {
                final int idx = i;
                futures.add(pool.submit(() -> {
                    ready.countDown();
                    start.await();
                    return put("/api/v1/products/" + productId,
                            "{\"name\":\"并发商品-R" + idx + "\",\"version\":0}");
                }));
            }
            assertThat(ready.await(5, TimeUnit.SECONDS)).isTrue();
            start.countDown();

            List<Integer> statuses = new ArrayList<>();
            for (Future<ResponseEntity<String>> future : futures) {
                statuses.add(future.get(30, TimeUnit.SECONDS).getStatusCode().value());
            }
            // 两个基于 version=0 的并发更新：条件 UPDATE 保证恰有一个成功，另一个冲突。
            assertThat(statuses).containsExactlyInAnyOrder(200, 409);

            ResponseEntity<String> detail = get("/api/v1/products/" + productId);
            expectStatus(detail, 200);
            assertThat(body(detail).path("version").asLong()).isEqualTo(1L);
            assertThat(body(detail).path("name").asText()).startsWith("并发商品-R");
        } finally {
            pool.shutdownNow();
        }
    }

    @Test
    void idempotencyKeyReuseWithDifferentBodyShouldConflictAndSameBodyReplay() {
        String key = "IDEM-CONFLICT-" + SUF;
        String firstBody = "{\"name\":\"幂等原版-" + SUF + "\"}";
        ResponseEntity<String> first =
                exchange("/api/v1/products", HttpMethod.POST, firstBody, key);
        expectStatus(first, 201);
        String productId = body(first).path("productId").asText();

        // 同键异体：409 IDEMPOTENCY_KEY_REUSED，且不会创建第二个商品。
        ResponseEntity<String> tampered = exchange("/api/v1/products", HttpMethod.POST,
                "{\"name\":\"幂等篡改-" + SUF + "\"}", key);
        expectStatus(tampered, 409);
        assertThat(body(tampered).path("bizCode").asText()).isEqualTo("IDEMPOTENCY_KEY_REUSED");

        // 同键同体：重放返回同一 productId。
        ResponseEntity<String> replay =
                exchange("/api/v1/products", HttpMethod.POST, firstBody, key);
        expectStatus(replay, 201);
        assertThat(body(replay).path("productId").asText()).isEqualTo(productId);
    }

    // ============================ 辅助方法 ============================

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

    private ResponseEntity<String> exchangeAs(String appId, String tenantId, String path, HttpMethod method,
                                              String jsonBody, String idempotencyKey, String ifMatch) {
        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(MediaType.APPLICATION_JSON);
        headers.set("X-App-Id", appId);
        headers.set("X-Tenant-Id", tenantId);
        if (idempotencyKey != null) {
            headers.set("Idempotency-Key", idempotencyKey);
        }
        if (ifMatch != null) {
            headers.set(HttpHeaders.IF_MATCH, "\"" + ifMatch + "\"");
        }
        return rest.exchange(path, method, new HttpEntity<>(jsonBody, headers), String.class);
    }

    private ResponseEntity<String> getAs(String appId, String tenantId, String path) {
        return exchangeAs(appId, tenantId, path, HttpMethod.GET, null, null, null);
    }

    private ResponseEntity<String> exchangeWithIfMatch(String path, String jsonBody, String ifMatch) {
        return exchangeAs(APP_ID, TENANT_ID, path, HttpMethod.PUT, jsonBody, null, ifMatch);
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

    private static boolean containsProductId(JsonNode array, String productId) {
        for (JsonNode node : array) {
            if (productId.equals(node.path("productId").asText())) {
                return true;
            }
        }
        return false;
    }

    private int countPublishStates(String productId, String status) {
        Integer count = jdbcTemplate.queryForObject("""
                SELECT COUNT(*) FROM product_channel_publish_state
                 WHERE product_id = ? AND status = ?
                """, Integer.class, productId, status);
        return count == null ? 0 : count;
    }

    private int countPublishRecords(String productId, String action) {
        Integer count = jdbcTemplate.queryForObject("""
                SELECT COUNT(*) FROM product_publish_record
                 WHERE product_id = ? AND action = ?
                """, Integer.class, productId, action);
        return count == null ? 0 : count;
    }

    private static boolean containsGrantId(JsonNode array, String grantId) {
        List<String> ids = new ArrayList<>();
        for (JsonNode node : array) {
            ids.add(node.path("grantId").asText());
        }
        return ids.contains(grantId);
    }
}
