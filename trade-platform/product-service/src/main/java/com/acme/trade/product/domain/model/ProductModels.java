package com.acme.trade.product.domain.model;

import java.time.Instant;
import java.util.List;
import java.util.Map;

/**
 * 商品中心领域模型集合：以不可变 record 承载各持久化聚合在端口层与基础设施/应用层之间传递。
 *
 * <p>这些类型不依赖 Spring / JDBC / Jackson；半结构化字段在领域内使用 JDK Map/List，
 * 由基础设施层负责 JSON 序列化。</p>
 */
public final class ProductModels {

    private ProductModels() {
    }

    public record Category(
            String categoryId, String appId, String tenantId, String parentId,
            String categoryCode, String categoryName, String categoryPath, int sortOrder,
            String status, long version, Instant createdAt, Instant updatedAt) {
    }

    public record AttributeDef(
            String attributeId, String appId, String tenantId, String attributeCode,
            String attributeName, String valueType, String scope, boolean required,
            String optionsJson, String status, long version, Instant createdAt, Instant updatedAt) {
    }

    public record Product(
            String productId, String appId, String tenantId, String productNo, String name,
            String description, String productType, String categoryId, String brandName,
            String status, String createdBy, String updatedBy, long version,
            Instant createdAt, Instant updatedAt) {
    }

    public record Sku(
            String skuId, String appId, String tenantId, String productId, String skuCode,
            String skuName, String barcode, Map<String, Object> specs, String status,
            Long weightGram, long version, Instant createdAt, Instant updatedAt) {
    }

    public record ProductMedia(
            String mediaId, String appId, String tenantId, String productId, String skuId,
            String mediaType, String storageKey, String fileName, String contentType, Long fileSize,
            int sortOrder, boolean primary, Instant createdAt) {
    }

    public record AttributeValue(
            String appId, String tenantId, String productId, String attributeId,
            String attributeCode, Object value, Instant createdAt, Instant updatedAt) {
    }

    public record PriceList(
            String priceListId, String appId, String tenantId, String code, String name,
            String currency, String regionCode, String channelCode, String status,
            Instant validFrom, Instant validTo, long version, Instant createdAt, Instant updatedAt) {
    }

    public record ProductPrice(
            String priceId, String appId, String tenantId, String priceListId, String skuId,
            String productId, String currency, long basePrice, Long listPrice, Long salePrice,
            long unitPrice, String priceType, Instant effectiveFrom, Instant effectiveTo,
            String status, long version, Instant createdAt, Instant updatedAt) {
    }

    public record RuleTier(
            String tierId, String ruleId, long minQty, Long maxQty, String calculationType,
            Long priceAmount, Integer discountBps, Long unitDiscount) {
    }

    public record PriceRule(
            String ruleId, String appId, String tenantId, String priceListId, String ruleCode,
            String name, String ruleType, int priority, int specificity,
            Map<String, Object> conditions, Map<String, Object> actions, List<RuleTier> tiers,
            String status, long version, Instant effectiveFrom, Instant effectiveTo, Instant publishedAt,
            String createdBy, Instant createdAt, Instant updatedAt) {
    }

    public record RuleVersion(
            String versionId, String appId, String tenantId, String ruleId, String ruleCode,
            long versionNo, String ruleSnapshot, String tiersSnapshot, String publishedBy,
            Instant publishedAt, Instant createdAt) {
    }

    public record QuoteLine(
            String quoteId, String skuId, String productId, int quantity,
            long baseUnitPrice, long finalUnitPrice, long unitPrice, long totalAmount, long discountAmount,
            String ruleId, String ruleCode, Long tierMinQty, Long tierMaxQty,
            Map<String, Object> detail, Instant createdAt) {
    }

    public record PriceQuote(
            String quoteId, String appId, String tenantId, String channelCode,
            String priceListCode, String userSegment, String currency,
            long totalAmount, long discountAmount, long payableAmount,
            List<Map<String, Object>> appliedRules, Instant expiresAt, Instant createdAt,
            long version, List<QuoteLine> items) {
    }

    public record Grant(
            String grantId, String appId, String tenantId, String productId, String targetTenantId,
            String targetAppId, String channelCode, String permissionType, String status,
            Instant validFrom, Instant validTo, String createdBy,
            Instant createdAt, Instant updatedAt, long version) {
    }

    public record PublishRecord(
            String recordId, String appId, String tenantId, String productId, String action,
            String fromStatus, String toStatus, String channelCode, long productVersion,
            String operatorId, String comment, Instant createdAt) {
    }

    /**
     * 商品在某渠道上的当前有效发布状态。
     *
     * <p>与不可变的 {@link PublishRecord} 历史互补：本记录按
     * (appId, tenantId, productId, channelCode) 唯一，只表达“当下是否在该渠道可售”。</p>
     */
    public record ChannelPublishState(
            String appId, String tenantId, String productId, String channelCode,
            String status, long productVersion, Instant publishedAt, Instant updatedAt) {
    }

    public record AuditLog(
            String auditId, String appId, String tenantId, String aggregateType, String aggregateId,
            String action, String operatorId, String beforeData, String afterData,
            String traceId, Instant createdAt) {
    }

    /**
     * 渠道商品视图模型：当前租户自有 PUBLISHED 商品 + 经授权可见的平台商品。
     */
    public record ChannelProduct(
            String productId, String productNo, String name, String categoryId,
            String status, String channelCode, boolean granted) {
    }
}
