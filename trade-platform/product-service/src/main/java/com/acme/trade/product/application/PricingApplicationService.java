package com.acme.trade.product.application;

import com.acme.trade.product.application.command.ProductCommands.PriceCreate;
import com.acme.trade.product.application.command.ProductCommands.PriceListCreate;
import com.acme.trade.product.application.command.ProductCommands.QuoteItemInput;
import com.acme.trade.product.application.command.ProductCommands.QuoteRequest;
import com.acme.trade.product.application.command.ProductCommands.RuleCreate;
import com.acme.trade.product.application.command.ProductCommands.RuleTierInput;
import com.acme.trade.product.application.command.ProductCommands.RuleUpdate;
import com.acme.trade.product.application.support.ProductPlatform;
import com.acme.trade.product.application.view.ProductViews.RuleValidationView;
import com.acme.trade.product.domain.model.ProductModels.Grant;
import com.acme.trade.product.domain.model.ProductModels.PriceList;
import com.acme.trade.product.domain.model.ProductModels.PriceQuote;
import com.acme.trade.product.domain.model.ProductModels.PriceRule;
import com.acme.trade.product.domain.model.ProductModels.ProductPrice;
import com.acme.trade.product.domain.model.ProductModels.QuoteLine;
import com.acme.trade.product.domain.model.ProductModels.RuleTier;
import com.acme.trade.product.domain.model.ProductModels.RuleVersion;
import com.acme.trade.product.domain.model.ProductModels.Sku;
import com.acme.trade.product.domain.port.ProductStores.GrantStore;
import com.acme.trade.product.domain.port.ProductStores.PricingStore;
import com.acme.trade.product.domain.port.ProductStores.ProductStore;
import com.acme.trade.product.domain.port.ProductStores.QuoteStore;
import com.acme.trade.product.domain.service.PricingEngine;
import com.acme.trade.product.domain.service.RuleConflictDetector;
import com.acme.trade.product.domain.service.RuleValidator;
import com.acme.trade.shared.context.AppContext;
import com.acme.trade.shared.error.BusinessException;
import com.acme.trade.shared.error.TradeErrorCode;
import com.fasterxml.jackson.core.type.TypeReference;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 价格表、SKU 价格、定价规则（DRAFT→校验→发布版本）与服务端报价用例。
 */
@Service
public class PricingApplicationService {

    private static final TypeReference<Map<String, Object>> MAP_TYPE = new TypeReference<>() {
    };

    private final PricingStore pricingStore;
    private final ProductStore productStore;
    private final QuoteStore quoteStore;
    private final GrantStore grantStore;
    private final ProductPlatform platform;
    private final long quoteTtlSeconds;

    public PricingApplicationService(PricingStore pricingStore,
                                     ProductStore productStore,
                                     QuoteStore quoteStore,
                                     GrantStore grantStore,
                                     ProductPlatform platform,
                                     @Value("${product.quote.ttl-seconds:900}") long quoteTtlSeconds) {
        this.pricingStore = pricingStore;
        this.productStore = productStore;
        this.quoteStore = quoteStore;
        this.grantStore = grantStore;
        this.platform = platform;
        this.quoteTtlSeconds = quoteTtlSeconds;
    }

    // ============================ 价格表 ============================

    @Transactional
    public PriceList createPriceList(AppContext ctx, PriceListCreate cmd) {
        if (cmd == null || isBlank(cmd.priceListCode()) || isBlank(cmd.name())) {
            throw new BusinessException(TradeErrorCode.VALIDATION_ERROR, "priceListCode 与 name 不能为空");
        }
        if (pricingStore.findPriceListByCode(ctx.appId(), ctx.tenantId(), cmd.priceListCode()).isPresent()) {
            throw new BusinessException(TradeErrorCode.VALIDATION_ERROR,
                    "价格表编码已存在: " + cmd.priceListCode());
        }
        Instant now = platform.now();
        PriceList priceList = new PriceList(
                platform.newId("LST"), ctx.appId(), ctx.tenantId(), cmd.priceListCode().trim(),
                cmd.name().trim(), isBlank(cmd.currency()) ? "CNY" : cmd.currency().trim(),
                cmd.regionCode(), cmd.channelCode(),
                isBlank(cmd.status()) ? "ACTIVE" : cmd.status(),
                cmd.validFrom(), cmd.validTo(), 0L, now, now);
        return pricingStore.insertPriceList(priceList);
    }

    @Transactional(readOnly = true)
    public List<PriceList> listPriceLists(AppContext ctx) {
        return pricingStore.listPriceLists(ctx.appId(), ctx.tenantId());
    }

    // ============================ SKU 价格 ============================

    @Transactional
    public ProductPrice upsertPrice(AppContext ctx, String priceListId, PriceCreate cmd) {
        PriceList priceList = pricingStore.findPriceList(priceListId, ctx.appId(), ctx.tenantId())
                .orElseThrow(() -> new BusinessException(TradeErrorCode.PRICE_LIST_NOT_FOUND));
        if (cmd == null || isBlank(cmd.skuId()) || cmd.basePrice() == null) {
            throw new BusinessException(TradeErrorCode.VALIDATION_ERROR, "skuId 与 basePrice 不能为空");
        }
        if (cmd.basePrice() < 0
                || (cmd.listPrice() != null && cmd.listPrice() < 0)
                || (cmd.salePrice() != null && cmd.salePrice() < 0)) {
            throw new BusinessException(TradeErrorCode.PRICE_RULE_INVALID, "价格金额不能为负（单位：分）");
        }
        Sku sku = productStore.findSku(cmd.skuId(), ctx.appId(), ctx.tenantId())
                .orElseThrow(() -> new BusinessException(TradeErrorCode.SKU_NOT_FOUND));

        Instant now = platform.now();
        long unitPrice = cmd.salePrice() != null ? cmd.salePrice() : cmd.basePrice();
        var existing = pricingStore.findPriceByListAndSku(ctx.appId(), ctx.tenantId(), priceListId, cmd.skuId());
        if (existing.isPresent()) {
            ProductPrice old = existing.get();
            ProductPrice updated = new ProductPrice(
                    old.priceId(), ctx.appId(), ctx.tenantId(), priceListId, cmd.skuId(), sku.productId(),
                    isBlank(cmd.currency()) ? priceList.currency() : cmd.currency(),
                    cmd.basePrice(), cmd.listPrice(), cmd.salePrice(), unitPrice, "BASE",
                    cmd.effectiveFrom() == null ? now : cmd.effectiveFrom(),
                    cmd.effectiveTo(),
                    isBlank(cmd.status()) ? "ACTIVE" : cmd.status(),
                    old.version(), old.createdAt(), now);
            pricingStore.updatePrice(updated);
            return pricingStore.findPriceByListAndSku(ctx.appId(), ctx.tenantId(), priceListId, cmd.skuId())
                    .orElseThrow();
        }
        ProductPrice price = new ProductPrice(
                platform.newId("PRC"), ctx.appId(), ctx.tenantId(), priceListId, cmd.skuId(),
                sku.productId(), isBlank(cmd.currency()) ? priceList.currency() : cmd.currency(),
                cmd.basePrice(), cmd.listPrice(), cmd.salePrice(), unitPrice, "BASE",
                cmd.effectiveFrom() == null ? now : cmd.effectiveFrom(),
                cmd.effectiveTo(), isBlank(cmd.status()) ? "ACTIVE" : cmd.status(),
                0L, now, now);
        return pricingStore.insertPrice(price);
    }

    // ============================ 定价规则 ============================

    @Transactional
    public PriceRule createRule(AppContext ctx, RuleCreate cmd) {
        if (cmd == null || isBlank(cmd.ruleCode()) || isBlank(cmd.name())) {
            throw new BusinessException(TradeErrorCode.VALIDATION_ERROR, "ruleCode 与 name 不能为空");
        }
        Instant now = platform.now();
        String ruleId = platform.newId("RUL");
        List<RuleTier> tiers = toTiers(cmd.tiers(), ruleId);
        PriceRule rule = new PriceRule(
                ruleId, ctx.appId(), ctx.tenantId(), cmd.priceListId(), cmd.ruleCode().trim(),
                cmd.name().trim(), isBlank(cmd.ruleType()) ? "DISCOUNT" : cmd.ruleType(),
                cmd.priority() == null ? 100 : cmd.priority(),
                cmd.conditions() == null ? 0 : cmd.conditions().size(),
                cmd.conditions() == null ? new LinkedHashMap<>() : cmd.conditions(),
                cmd.actions() == null ? new LinkedHashMap<>() : cmd.actions(),
                tiers, "DRAFT", 1L, cmd.effectiveFrom(), cmd.effectiveTo(), null,
                ctx.traceId(), now, now);
        return pricingStore.insertRule(rule);
    }

    @Transactional
    public PriceRule updateRule(AppContext ctx, String ruleId, RuleUpdate cmd) {
        PriceRule existing = pricingStore.findRule(ruleId, ctx.appId(), ctx.tenantId())
                .orElseThrow(() -> new BusinessException(TradeErrorCode.PRICE_RULE_NOT_FOUND));
        if (!"DRAFT".equals(existing.status())) {
            throw new BusinessException(TradeErrorCode.PRODUCT_STATE_INVALID,
                    "仅 DRAFT 状态规则可修改，当前状态: " + existing.status());
        }
        if (cmd == null) {
            throw new BusinessException(TradeErrorCode.VALIDATION_ERROR, "请求体不能为空");
        }
        List<RuleTier> tiers = cmd.tiers() == null ? existing.tiers() : toTiers(cmd.tiers(), ruleId);
        PriceRule updated = new PriceRule(
                existing.ruleId(), existing.appId(), existing.tenantId(), existing.priceListId(),
                existing.ruleCode(),
                cmd.name() == null ? existing.name() : cmd.name(),
                cmd.ruleType() == null ? existing.ruleType() : cmd.ruleType(),
                cmd.priority() == null ? existing.priority() : cmd.priority(),
                cmd.conditions() == null ? existing.specificity() : cmd.conditions().size(),
                cmd.conditions() == null ? existing.conditions() : cmd.conditions(),
                cmd.actions() == null ? existing.actions() : cmd.actions(),
                tiers, existing.status(), existing.version(),
                cmd.effectiveFrom() == null ? existing.effectiveFrom() : cmd.effectiveFrom(),
                cmd.effectiveTo() == null ? existing.effectiveTo() : cmd.effectiveTo(),
                existing.publishedAt(), existing.createdBy(), existing.createdAt(), platform.now());
        pricingStore.updateRuleDraft(updated);
        return pricingStore.findRule(ruleId, ctx.appId(), ctx.tenantId()).orElseThrow();
    }

    @Transactional(readOnly = true)
    public RuleValidationView validateRule(AppContext ctx, String ruleId) {
        PriceRule rule = pricingStore.findRule(ruleId, ctx.appId(), ctx.tenantId())
                .orElseThrow(() -> new BusinessException(TradeErrorCode.PRICE_RULE_NOT_FOUND));
        List<String> messages = RuleValidator.validate(rule);
        List<RuleConflictDetector.Conflict> conflicts = RuleConflictDetector.detect(
                rule, pricingStore.listRules(ctx.appId(), ctx.tenantId(), "PUBLISHED"));
        List<Map<String, Object>> conflictMaps = conflicts.stream().map(this::conflictToMap).toList();
        return new RuleValidationView(messages.isEmpty() && conflicts.isEmpty(), messages, conflictMaps);
    }

    @Transactional
    public PriceRule publishRule(AppContext ctx, String ruleId, String operator) {
        PriceRule rule = pricingStore.findRule(ruleId, ctx.appId(), ctx.tenantId())
                .orElseThrow(() -> new BusinessException(TradeErrorCode.PRICE_RULE_NOT_FOUND));
        if ("PUBLISHED".equals(rule.status())) {
            return rule;
        }
        List<String> messages = RuleValidator.validate(rule);
        if (!messages.isEmpty()) {
            throw new BusinessException(TradeErrorCode.PRICE_RULE_INVALID,
                    "规则校验未通过", Map.of("messages", messages));
        }
        List<RuleConflictDetector.Conflict> conflicts = RuleConflictDetector.detect(
                rule, pricingStore.listRules(ctx.appId(), ctx.tenantId(), "PUBLISHED"));
        if (!conflicts.isEmpty()) {
            throw new BusinessException(TradeErrorCode.PRICE_RULE_CONFLICT,
                    "规则与已发布规则冲突", Map.of("conflicts", conflicts.stream().map(this::conflictToMap).toList()));
        }

        Instant now = platform.now();
        pricingStore.updateRuleStatus(ruleId, ctx.appId(), ctx.tenantId(), "PUBLISHED", now, rule.version());

        String ruleSnapshot = platform.toJson(platform.objectMapper().convertValue(rule, MAP_TYPE));
        String tiersSnapshot = platform.toJson(rule.tiers());
        pricingStore.insertRuleVersion(new RuleVersion(
                platform.newId("RUV"), ctx.appId(), ctx.tenantId(), ruleId, rule.ruleCode(),
                rule.version(), ruleSnapshot, tiersSnapshot, operator, now, now));

        platform.appendEvent(ctx, "PRICE_RULE", ruleId, "price_rule.published", Map.of(
                "ruleCode", rule.ruleCode(), "ruleType", rule.ruleType(),
                "priority", rule.priority(), "version", rule.version()));

        return pricingStore.findRule(ruleId, ctx.appId(), ctx.tenantId()).orElseThrow();
    }

    @Transactional(readOnly = true)
    public List<RuleVersion> listRuleVersions(AppContext ctx, String ruleId) {
        pricingStore.findRule(ruleId, ctx.appId(), ctx.tenantId())
                .orElseThrow(() -> new BusinessException(TradeErrorCode.PRICE_RULE_NOT_FOUND));
        return pricingStore.listRuleVersions(ruleId, ctx.appId(), ctx.tenantId());
    }

    private List<RuleTier> toTiers(List<RuleTierInput> inputs, String ruleId) {
        if (inputs == null) {
            return List.of();
        }
        List<RuleTier> tiers = new ArrayList<>();
        long index = 0;
        for (RuleTierInput input : inputs) {
            if (input == null || input.minQty() == null) {
                throw new BusinessException(TradeErrorCode.PRICE_RULE_INVALID, "阶梯 minQty 不能为空");
            }
            String calc = input.calculationType();
            if (calc == null || calc.isBlank()) {
                if (input.price() != null) {
                    calc = PricingEngine.CALC_FIXED_PRICE;
                } else if (input.discountBps() != null) {
                    calc = PricingEngine.CALC_DISCOUNT_BPS;
                } else {
                    calc = PricingEngine.CALC_UNIT_DISCOUNT;
                }
            }
            tiers.add(new RuleTier(
                    platform.newId("TIR"), ruleId, input.minQty(), input.maxQty(), calc,
                    input.price(), input.discountBps() == null ? null : input.discountBps().intValue(),
                    input.unitDiscount()));
            index++;
        }
        return tiers;
    }

    private Map<String, Object> conflictToMap(RuleConflictDetector.Conflict c) {
        Map<String, Object> map = new LinkedHashMap<>();
        map.put("ruleId", c.ruleId());
        map.put("ruleCode", c.ruleCode());
        map.put("priority", c.priority());
        map.put("reason", c.reason());
        return map;
    }

    // ============================ 报价 ============================

    @Transactional
    public PriceQuote quote(AppContext ctx, QuoteRequest req) {
        if (req == null || req.items() == null || req.items().isEmpty()) {
            throw new BusinessException(TradeErrorCode.VALIDATION_ERROR, "报价 items 不能为空");
        }
        String channelCode = req.channelCode();
        String userSegment = req.userSegment();
        String priceListCode = req.priceListCode();
        Instant now = platform.now();

        List<PricingEngine.LineInput> lineInputs = new ArrayList<>();
        Map<String, Sku> skuCache = new LinkedHashMap<>();
        java.util.Set<String> currencies = new java.util.LinkedHashSet<>();
        for (QuoteItemInput item : req.items()) {
            if (item == null || isBlank(item.skuId()) || item.quantity() == null || item.quantity() <= 0) {
                throw new BusinessException(TradeErrorCode.VALIDATION_ERROR,
                        "每个报价条目必须包含 skuId 与正整数 quantity");
            }
            Sku sku = productStore.findSku(item.skuId(), ctx.appId(), ctx.tenantId())
                    .orElseThrow(() -> new BusinessException(TradeErrorCode.SKU_NOT_FOUND,
                            "SKU 不存在: " + item.skuId()));
            if (!"ACTIVE".equals(sku.status())) {
                throw new BusinessException(TradeErrorCode.PRODUCT_STATE_INVALID,
                        "SKU 已停用，不能报价: " + sku.skuCode());
            }
            var product = productStore.findProduct(sku.productId(), ctx.appId(), ctx.tenantId())
                    .orElseThrow(() -> new BusinessException(TradeErrorCode.PRODUCT_NOT_FOUND,
                            "商品不存在: " + sku.productId()));
            if (!"PUBLISHED".equals(product.status())) {
                throw new BusinessException(TradeErrorCode.PRODUCT_STATE_INVALID,
                        "商品未发布，不能报价: " + product.productNo());
            }
            assertChannelAuthorized(ctx, product.productId(), channelCode, now);
            ProductPrice price = pricingStore.findEffectivePriceForSku(
                    ctx.appId(), ctx.tenantId(), sku.skuId(), priceListCode, now)
                    .orElseThrow(() -> new BusinessException(TradeErrorCode.PRICE_NOT_CONFIGURED,
                            "SKU 暂无生效价格: " + sku.skuCode()));
            currencies.add(price.currency());
            skuCache.put(sku.skuId(), sku);
            lineInputs.add(new PricingEngine.LineInput(
                    sku.skuId(), sku.productId(), null, item.quantity(), price.unitPrice()));
        }
        if (currencies.size() > 1) {
            throw new BusinessException(TradeErrorCode.VALIDATION_ERROR,
                    "同一报价单不允许混用多种币种: " + currencies);
        }
        String currency = currencies.isEmpty() ? "CNY" : currencies.iterator().next();

        List<PriceRule> publishedRules = pricingStore.listRules(ctx.appId(), ctx.tenantId(), "PUBLISHED");
        List<PricingEngine.RuleSpec> ruleSpecs = publishedRules.stream()
                .map(r -> new PricingEngine.RuleSpec(
                        r.ruleId(), r.ruleCode(), r.version(), r.priority(), r.specificity(),
                        r.conditions(), r.actions(),
                        r.tiers().stream().map(t -> new PricingEngine.Tier(
                                t.minQty(), t.maxQty(), t.calculationType(),
                                t.priceAmount(), t.discountBps(), t.unitDiscount())).toList()))
                .toList();

        PricingEngine.QuoteResult result;
        try {
            result = PricingEngine.quote(
                    new PricingEngine.MatchContext(channelCode, userSegment), lineInputs, ruleSpecs);
        } catch (IllegalArgumentException e) {
            throw new BusinessException(TradeErrorCode.PRICE_RULE_INVALID, e.getMessage());
        }

        String quoteId = platform.newId("QTE");
        Instant expiresAt = now.plus(quoteTtlSeconds, ChronoUnit.SECONDS);

        List<Map<String, Object>> appliedRules = result.appliedRules().stream()
                .map(trace -> platform.objectMapper().convertValue(trace, MAP_TYPE))
                .toList();

        List<QuoteLine> quoteLines = new ArrayList<>();
        for (PricingEngine.LineResult line : result.lines()) {
            Sku sku = skuCache.get(line.skuId());
            PricingEngine.AppliedTrace trace = line.appliedRule();
            Map<String, Object> detail = new LinkedHashMap<>();
            detail.put("skuCode", sku.skuCode());
            detail.put("skuName", sku.skuName());
            if (trace != null) {
                detail.put("calculationType", trace.calculationType());
                detail.put("calculationValue", trace.calculationValue());
            }
            quoteLines.add(new QuoteLine(
                    quoteId, line.skuId(), sku.productId(), line.quantity(),
                    line.baseUnitPrice(), line.finalUnitPrice(), line.finalUnitPrice(),
                    line.totalAmount(), line.discountAmount(),
                    trace == null ? null : trace.ruleId(),
                    trace == null ? null : trace.ruleCode(),
                    trace == null ? null : trace.tierMinQty(),
                    trace == null ? null : trace.tierMaxQty(),
                    detail, now));
        }

        PriceQuote quote = new PriceQuote(
                quoteId, ctx.appId(), ctx.tenantId(), channelCode, priceListCode, userSegment,
                currency, result.totalAmount(), result.discountAmount(), result.payableAmount(),
                appliedRules, expiresAt, now, 0L, quoteLines);
        quoteStore.insertQuote(quote);

        platform.appendEvent(ctx, "PRICE_QUOTE", quoteId, "price.quoted", Map.of(
                "channelCode", channelCode == null ? "" : channelCode,
                "totalAmount", result.totalAmount(),
                "payableAmount", result.payableAmount(),
                "ruleHits", appliedRules.size()));
        return quote;
    }

    @Transactional(readOnly = true)
    public PriceQuote getQuote(AppContext ctx, String quoteId) {
        PriceQuote quote = quoteStore.findQuote(quoteId, ctx.appId(), ctx.tenantId())
                .orElseThrow(() -> new BusinessException(TradeErrorCode.PRICE_QUOTE_NOT_FOUND));
        if (quote.expiresAt() != null && quote.expiresAt().isBefore(platform.now())) {
            throw new BusinessException(TradeErrorCode.PRICE_QUOTE_EXPIRED);
        }
        return quote;
    }

    private static boolean isBlank(String s) {
        return s == null || s.isBlank();
    }

    /**
     * 渠道授权校验口径：自有商品默认可售。
     *
     * <p>仅当商品已存在授权记录时，才要求存在一条对当前渠道有效（ACTIVE、在有效期内、
     * 渠道匹配或为全渠道授权）的授权；全部授权被撤销、过期或失效时禁止报价。</p>
     */
    private void assertChannelAuthorized(AppContext ctx, String productId, String channelCode, Instant now) {
        List<Grant> grants = grantStore.listGrants(ctx.appId(), ctx.tenantId(), null, null, productId, null);
        if (grants.isEmpty()) {
            return;
        }
        boolean valid = grants.stream().anyMatch(grant -> isGrantValidForChannel(grant, channelCode, now));
        if (!valid) {
            throw new BusinessException(TradeErrorCode.PRODUCT_NOT_AUTHORIZED,
                    "商品在该渠道的授权已撤销、过期或失效");
        }
    }

    private static boolean isGrantValidForChannel(Grant grant, String channelCode, Instant now) {
        if (!"ACTIVE".equals(grant.status())) {
            return false;
        }
        boolean channelMatched = grant.channelCode() == null || grant.channelCode().isBlank()
                || grant.channelCode().equals(channelCode);
        if (!channelMatched) {
            return false;
        }
        if (grant.validFrom() != null && grant.validFrom().isAfter(now)) {
            return false;
        }
        return grant.validTo() == null || grant.validTo().isAfter(now);
    }
}
