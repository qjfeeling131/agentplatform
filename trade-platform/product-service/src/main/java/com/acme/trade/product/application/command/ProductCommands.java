package com.acme.trade.product.application.command;

import java.time.Instant;
import java.util.List;
import java.util.Map;

/**
 * 商品中心全部写用例的命令契约（Controller 直接绑定这些 record，避免重复 DTO）。
 *
 * <p>字段均为可空包装类型或可空集合；必填校验在应用服务内显式完成并抛出业务错误码。</p>
 */
public final class ProductCommands {

    private ProductCommands() {
    }

    public record CategoryCreate(
            String parentId,
            String categoryCode,
            String categoryName,
            Integer sortOrder) {
    }

    public record CategoryUpdate(
            String parentId,
            String categoryName,
            Integer sortOrder,
            Long version) {
    }

    public record AttributeCreate(
            String attributeCode,
            String attributeName,
            String valueType,
            String scope,
            Boolean required,
            List<String> options) {
    }

    public record ProductCreate(
            String productNo,
            String name,
            String description,
            String productType,
            String categoryId,
            String brandName,
            List<AttributeInput> attributes,
            List<MediaInput> media,
            List<SkuCreate> skus) {
    }

    public record AttributeInput(String attributeId, String attributeCode, Object value) {
    }

    public record MediaInput(
            String mediaType, String storageKey, String fileName,
            String contentType, Long fileSize, Integer sortOrder, Boolean primary) {
    }

    public record ProductUpdate(
            String name,
            String description,
            String categoryId,
            String brandName,
            Long version) {
    }

    public record SkuCreate(
            String skuCode,
            String skuName,
            String barcode,
            Map<String, Object> specs,
            Long weightGram) {
    }

    public record SkuUpdate(
            String skuName,
            String barcode,
            Map<String, Object> specs,
            Long weightGram,
            Long version) {
    }

    /**
     * 生命周期命令。
     *
     * @param channelCodes 仅 publish 生效：发布到哪些渠道；为空表示不限定渠道
     *                     （兼容历史商品按“已发布即全渠道可见”处理）。下架始终关闭全部有效渠道。
     */
    public record LifecycleCommand(String reason, String comment, List<String> channelCodes) {
    }

    public record PriceListCreate(
            String priceListCode,
            String name,
            String currency,
            String regionCode,
            String channelCode,
            String status,
            Instant validFrom,
            Instant validTo) {
    }

    public record PriceCreate(
            String skuId,
            Long basePrice,
            Long listPrice,
            Long salePrice,
            String currency,
            Instant effectiveFrom,
            Instant effectiveTo,
            String status) {
    }

    public record RuleTierInput(
            Long minQty,
            Long maxQty,
            String calculationType,
            Long price,
            Long discountBps,
            Long unitDiscount) {
    }

    public record RuleCreate(
            String ruleCode,
            String name,
            String ruleType,
            Integer priority,
            String priceListId,
            Map<String, Object> conditions,
            Map<String, Object> actions,
            List<RuleTierInput> tiers,
            Instant effectiveFrom,
            Instant effectiveTo) {
    }

    public record RuleUpdate(
            String name,
            String ruleType,
            Integer priority,
            Map<String, Object> conditions,
            Map<String, Object> actions,
            List<RuleTierInput> tiers,
            Instant effectiveFrom,
            Instant effectiveTo) {
    }

    public record QuoteRequest(
            String channelCode,
            String priceListCode,
            String userSegment,
            List<QuoteItemInput> items) {
    }

    public record QuoteItemInput(String skuId, Integer quantity) {
    }

    public record GrantCreate(
            String productId,
            String channelCode,
            String appId,
            String targetTenantId,
            String permissionType,
            Instant validFrom,
            Instant validTo) {
    }
}
