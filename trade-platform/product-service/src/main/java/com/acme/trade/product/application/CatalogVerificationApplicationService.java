package com.acme.trade.product.application;

import com.acme.trade.product.application.command.ProductCommands.QuoteItemInput;
import com.acme.trade.product.application.command.ProductCommands.QuoteRequest;
import com.acme.trade.product.domain.model.ProductModels.Grant;
import com.acme.trade.product.domain.model.ProductModels.PriceQuote;
import com.acme.trade.product.domain.model.ProductModels.Product;
import com.acme.trade.product.domain.model.ProductModels.QuoteLine;
import com.acme.trade.product.domain.model.ProductModels.Sku;
import com.acme.trade.product.domain.port.ProductStores.GrantStore;
import com.acme.trade.product.domain.port.ProductStores.ProductStore;
import com.acme.trade.product.domain.port.ProductStores.QuoteStore;
import com.acme.trade.shared.context.AppContext;
import com.acme.trade.shared.error.BusinessException;
import com.acme.trade.shared.error.TradeErrorCode;
import org.springframework.stereotype.Service;

import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * 下单前目录强校验用例（P-006/P-007/P-008）：
 * SKU 归属解析 → 商品上架状态 → 渠道授权（targetApp/targetTenant）→ 服务端核价。
 *
 * <p>仅服务于 order-service 显式启用 catalogVerification 的目录商品订单；
 * AGENT_SERVICE 自由行项目不经过本服务。任一校验不通过立即抛 {@link BusinessException}，
 * 由全局异常处理器转换为对应 HTTP 状态与统一错误体。</p>
 */
@Service
public class CatalogVerificationApplicationService {

    public static final String DEFAULT_CHANNEL = "WEB";

    private final ProductStore productStore;
    private final GrantStore grantStore;
    private final QuoteStore quoteStore;
    private final PricingApplicationService pricingService;

    public CatalogVerificationApplicationService(ProductStore productStore,
                                                  GrantStore grantStore,
                                                  QuoteStore quoteStore,
                                                  PricingApplicationService pricingService) {
        this.productStore = productStore;
        this.grantStore = grantStore;
        this.quoteStore = quoteStore;
        this.pricingService = pricingService;
    }

    /**
     * 核验请求。appId/tenantId 可由请求体显式携带，缺失时由 Controller 用 X-App-Id/X-Tenant-Id 头兜底。
     */
    public record VerifyRequest(String appId, String tenantId, String channelCode,
                                String quoteId, List<Item> items) {

        public record Item(String skuId, String productId, Integer quantity,
                           Long unitAmount, Long totalAmount) {
        }
    }

    public record ItemResult(String skuId, String productId, int quantity,
                             long authoritativeUnitAmount, long authoritativeTotalAmount,
                             String currency, String productStatus, boolean granted) {
    }

    public record VerifyResponse(boolean accepted, String channelCode, String quoteId,
                                 String currency, List<ItemResult> items) {
    }

    public VerifyResponse verify(VerifyRequest request, String headerAppId, String headerTenantId) {
        if (request == null) {
            throw new BusinessException(TradeErrorCode.VALIDATION_ERROR, "核验请求体不能为空");
        }
        String appId = firstNonBlank(request.appId(), headerAppId);
        String tenantId = firstNonBlank(request.tenantId(), headerTenantId);
        if (isBlank(appId) || isBlank(tenantId)) {
            throw new BusinessException(TradeErrorCode.APP_CONTEXT_MISSING,
                    "内部核验必须通过请求体或 X-App-Id/X-Tenant-Id 头提供应用身份");
        }
        String channelCode = isBlank(request.channelCode()) ? DEFAULT_CHANNEL : request.channelCode().trim();
        if (request.items() == null || request.items().isEmpty()) {
            throw new BusinessException(TradeErrorCode.VALIDATION_ERROR, "核验 items 不能为空");
        }

        // 可选：基于已生成报价单核价（校验归属与有效期）。
        PriceQuote fixedQuote = null;
        if (!isBlank(request.quoteId())) {
            String quoteId = request.quoteId().trim();
            fixedQuote = quoteStore.findQuote(quoteId, appId, tenantId)
                    .orElseThrow(() -> new BusinessException(TradeErrorCode.PRICE_QUOTE_NOT_FOUND,
                            "报价单不存在: " + quoteId));
            if (fixedQuote.expiresAt() != null && fixedQuote.expiresAt().isBefore(Instant.now())) {
                throw new BusinessException(TradeErrorCode.PRICE_QUOTE_EXPIRED,
                        "报价单已过期，请重新试算: " + quoteId);
            }
        }

        // 步骤 1~3：逐项完成 SKU 解析/归属、商品状态、渠道授权（fail-fast）。
        List<ResolvedItem> resolved = new ArrayList<>();
        for (VerifyRequest.Item item : request.items()) {
            if (item == null || isBlank(item.skuId())) {
                throw new BusinessException(TradeErrorCode.VALIDATION_ERROR, "每个核验条目必须包含 skuId");
            }
            int quantity = item.quantity() == null ? 1 : item.quantity();
            if (quantity <= 0) {
                throw new BusinessException(TradeErrorCode.VALIDATION_ERROR, "核验条目 quantity 必须为正整数");
            }
            String skuRef = item.skuId().trim();

            // skuId 兼容两种形态：product_sku.sku_id（生成 ID）或 sku_code（业务编码）。
            Sku sku = productStore.findSku(skuRef, appId, tenantId)
                    .or(() -> productStore.findSkuByCode(appId, tenantId, skuRef))
                    .orElseThrow(() -> new BusinessException(TradeErrorCode.SKU_NOT_FOUND,
                            "商品 SKU 不存在: " + skuRef));

            if (!isBlank(item.productId()) && !item.productId().trim().equals(sku.productId())) {
                // 覆盖 P-008“其他商品的 SKU ID”：SKU 存在但不属于请求声明的 productId。
                throw new BusinessException(TradeErrorCode.SKU_NOT_FOUND,
                        "SKU 与商品不匹配: skuId=" + skuRef + " productId=" + item.productId().trim());
            }

            Product product = productStore.findProduct(sku.productId(), appId, tenantId)
                    .orElseThrow(() -> new BusinessException(TradeErrorCode.PRODUCT_NOT_FOUND,
                            "SKU 所属商品不存在: " + sku.productId()));

            // 步骤 2：商品必须处于 PUBLISHED（下架/未发布/归档一律拒绝，覆盖 P-006）。
            if (!"PUBLISHED".equals(product.status())) {
                throw new BusinessException(TradeErrorCode.PRODUCT_STATE_INVALID,
                        "商品当前状态不允许销售下单: productId=" + product.productId()
                                + " status=" + product.status());
            }

            // 步骤 3：渠道授权必须对当前 app/tenant/channel 有效（覆盖 P-006 授权侧面）。
            assertGranted(appId, tenantId, channelCode, product.productId());

            resolved.add(new ResolvedItem(item, sku, product, quantity));
        }

        // 步骤 4：服务端核价。quoteId 路径取报价单快照；否则复用与 POST /api/v1/prices/quote
        // 完全相同的报价用例（含生效价、阶梯规则与币种收敛）实时试算。
        Map<String, QuoteLine> authoritativeLines;
        String currency;
        String effectiveQuoteId;
        if (fixedQuote != null) {
            authoritativeLines = indexLines(fixedQuote.items());
            currency = fixedQuote.currency();
            effectiveQuoteId = fixedQuote.quoteId();
        } else {
            List<QuoteItemInput> quoteInputs = resolved.stream()
                    .map(r -> new QuoteItemInput(r.sku().skuId(), r.quantity()))
                    .toList();
            PriceQuote liveQuote = pricingService.quote(
                    new AppContext(appId, tenantId, "internal-catalog-verify"),
                    new QuoteRequest(channelCode, null, null, quoteInputs));
            authoritativeLines = indexLines(liveQuote.items());
            currency = liveQuote.currency();
            effectiveQuoteId = liveQuote.quoteId();
        }

        List<ItemResult> results = new ArrayList<>();
        for (ResolvedItem r : resolved) {
            QuoteLine line = authoritativeLines.get(r.sku().skuId());
            if (line == null) {
                throw new BusinessException(TradeErrorCode.PRICE_NOT_CONFIGURED,
                        "服务端核价结果缺少 SKU: " + r.sku().skuId());
            }
            long authoritativeUnit = line.finalUnitPrice();
            long authoritativeTotal = line.totalAmount();

            Long requestUnit = r.request().unitAmount();
            Long requestTotal = r.request().totalAmount();
            if (requestUnit != null) {
                if (requestUnit != authoritativeUnit) {
                    throw amountInvalid(r, authoritativeUnit, requestUnit, "单价");
                }
            } else if (requestTotal != null && requestTotal != authoritativeTotal) {
                throw amountInvalid(r, authoritativeTotal, requestTotal, "行总价");
            }
            results.add(new ItemResult(
                    r.sku().skuId(), r.product().productId(), r.quantity(),
                    authoritativeUnit, authoritativeTotal, currency,
                    r.product().status(), true));
        }

        return new VerifyResponse(true, channelCode, effectiveQuoteId, currency, results);
    }

    private BusinessException amountInvalid(ResolvedItem r, long authoritative, long request, String field) {
        Map<String, Object> details = new HashMap<>();
        details.put("skuId", r.sku().skuId());
        details.put("productId", r.product().productId());
        details.put("field", field);
        details.put("authoritativeAmount", authoritative);
        details.put("requestAmount", request);
        return new BusinessException(TradeErrorCode.ORDER_AMOUNT_INVALID,
                "订单" + field + "与商品中心权威核价不一致: request=" + request
                        + " authoritative=" + authoritative + " skuId=" + r.sku().skuId(),
                details);
    }

    /**
     * 授权口径：product_channel_grant 中必须存在 productId + channel + targetAppId=当前应用
     * + targetTenantId=当前租户（或历史空租户通配）的 ACTIVE 且在有效期内记录。
     * 存在同目标授权但已撤销时给 GRANT_REVOKED，其余无授权给 PRODUCT_NOT_AUTHORIZED。
     */
    private void assertGranted(String appId, String tenantId, String channelCode, String productId) {
        // 不在 SQL 层限定 channelCode：与 PricingApplicationService 的报价授权口径一致，
        // 允许 channel_code 为空的全渠道授权，渠道匹配在 isGrantValid 中判定。
        List<Grant> grants = grantStore.listGrants(appId, tenantId, null, null, productId, null);
        List<Grant> targetGrants = grants.stream()
                .filter(g -> appId.equals(g.targetAppId()))
                .filter(g -> isBlank(g.targetTenantId()) || tenantId.equals(g.targetTenantId()))
                .toList();
        if (targetGrants.isEmpty()) {
            throw new BusinessException(TradeErrorCode.PRODUCT_NOT_AUTHORIZED,
                    "商品未授权当前应用在该渠道销售: productId=" + productId
                            + " appId=" + appId + " channel=" + channelCode);
        }
        Instant now = Instant.now();
        boolean valid = targetGrants.stream().anyMatch(g -> isGrantValid(g, channelCode, now));
        if (valid) {
            return;
        }
        boolean revoked = targetGrants.stream().anyMatch(g -> "REVOKED".equals(g.status()));
        if (revoked) {
            throw new BusinessException(TradeErrorCode.GRANT_REVOKED,
                    "商品渠道授权已撤销: productId=" + productId + " channel=" + channelCode);
        }
        throw new BusinessException(TradeErrorCode.PRODUCT_NOT_AUTHORIZED,
                "商品渠道授权已过期或失效: productId=" + productId + " channel=" + channelCode);
    }

    private static boolean isGrantValid(Grant grant, String channelCode, Instant now) {
        if (!"ACTIVE".equals(grant.status())) {
            return false;
        }
        boolean channelMatched = isBlank(grant.channelCode()) || grant.channelCode().equals(channelCode);
        if (!channelMatched) {
            return false;
        }
        if (grant.validFrom() != null && grant.validFrom().isAfter(now)) {
            return false;
        }
        return grant.validTo() == null || grant.validTo().isAfter(now);
    }

    private static Map<String, QuoteLine> indexLines(List<QuoteLine> lines) {
        Map<String, QuoteLine> map = new HashMap<>();
        if (lines != null) {
            for (QuoteLine line : lines) {
                map.put(line.skuId(), line);
            }
        }
        return map;
    }

    private static String firstNonBlank(String... values) {
        if (values == null) {
            return null;
        }
        for (String v : values) {
            if (!isBlank(v)) {
                return v.trim();
            }
        }
        return null;
    }

    private static boolean isBlank(String s) {
        return s == null || s.isBlank();
    }

    private record ResolvedItem(VerifyRequest.Item request, Sku sku, Product product, int quantity) {
    }
}
