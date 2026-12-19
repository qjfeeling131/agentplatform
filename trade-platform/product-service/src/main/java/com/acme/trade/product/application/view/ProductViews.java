package com.acme.trade.product.application.view;

import com.acme.trade.product.domain.model.ProductModels.ProductMedia;
import com.acme.trade.product.domain.model.ProductModels.Sku;

import java.time.Instant;
import java.util.List;

/**
 * 商品中心组合视图：分页包装、商品详情聚合、属性视图与规则校验结果。
 * 简单聚合（类目/SKU/价格/规则/授权等）直接返回 domain record。
 */
public final class ProductViews {

    private ProductViews() {
    }

    /**
     * 统一分页结构：items / page / size / total。
     */
    public record PageView<T>(List<T> items, int page, int size, long total) {
    }

    public record AttributeView(String attributeId, String attributeCode, String attributeName, Object value) {
    }

    /**
     * 商品详情：SPU 基础字段 + skus / attributes / media / version / status。
     */
    public record ProductDetail(
            String productId,
            String productNo,
            String name,
            String description,
            String productType,
            String categoryId,
            String brandName,
            String status,
            long version,
            String createdBy,
            String updatedBy,
            Instant createdAt,
            Instant updatedAt,
            List<Sku> skus,
            List<AttributeView> attributes,
            List<ProductMedia> media) {
    }

    /**
     * 规则校验结果：valid=false 时 messages/conflicts 给出具体原因，HTTP 仍为 200。
     */
    public record RuleValidationView(
            boolean valid,
            List<String> messages,
            List<java.util.Map<String, Object>> conflicts) {
    }
}
