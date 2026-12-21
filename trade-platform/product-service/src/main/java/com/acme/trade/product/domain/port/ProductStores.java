package com.acme.trade.product.domain.port;

import com.acme.trade.product.domain.model.ProductModels.AttributeDef;
import com.acme.trade.product.domain.model.ProductModels.AttributeValue;
import com.acme.trade.product.domain.model.ProductModels.AuditLog;
import com.acme.trade.product.domain.model.ProductModels.Category;
import com.acme.trade.product.domain.model.ProductModels.ChannelProduct;
import com.acme.trade.product.domain.model.ProductModels.ChannelPublishState;
import com.acme.trade.product.domain.model.ProductModels.Grant;
import com.acme.trade.product.domain.model.ProductModels.PriceList;
import com.acme.trade.product.domain.model.ProductModels.PriceQuote;
import com.acme.trade.product.domain.model.ProductModels.PriceRule;
import com.acme.trade.product.domain.model.ProductModels.Product;
import com.acme.trade.product.domain.model.ProductModels.ProductMedia;
import com.acme.trade.product.domain.model.ProductModels.ProductPrice;
import com.acme.trade.product.domain.model.ProductModels.PublishRecord;
import com.acme.trade.product.domain.model.ProductModels.RuleVersion;
import com.acme.trade.product.domain.model.ProductModels.Sku;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

/**
 * 商品中心仓储端口集合：按聚合簇拆为 5 个内聚接口，由 infrastructure 的 JDBC 适配器实现。
 *
 * <p>应用层只依赖本端口（domain），不直接依赖 infrastructure，保持分层可测试。</p>
 */
public final class ProductStores {

    private ProductStores() {
    }

    /** 类目树 + 属性定义。 */
    public interface CatalogStore {

        Category insertCategory(Category category);

        /**
         * 更新类目可变字段（parentId/name/sortOrder/status）。
         *
         * @param expectedVersion 非空时带乐观锁条件；为空则末写胜出
         */
        void updateCategory(Category category, Long expectedVersion);

        Optional<Category> findCategory(String appId, String tenantId, String categoryId);

        List<Category> listCategories(String appId, String tenantId, String parentId);

        AttributeDef insertAttribute(AttributeDef attribute);

        Optional<AttributeDef> findAttributeByCode(String appId, String tenantId, String attributeCode);

        List<AttributeDef> listAttributes(String appId, String tenantId);
    }

    /** 商品 SPU / SKU / 媒体 / 属性值。 */
    public interface ProductStore {

        Product insertProduct(Product product);

        void updateProductBasic(Product product, Long expectedVersion);

        void updateProductStatus(String productId, String appId, String tenantId,
                                 String status, String updatedBy, Long expectedVersion);

        Optional<Product> findProduct(String productId, String appId, String tenantId);

        Optional<Product> findProductByNo(String appId, String tenantId, String productNo);

        List<Product> searchProducts(String appId, String tenantId, String status,
                                     String categoryId, String keyword, int limit, long offset);

        long countProducts(String appId, String tenantId, String status,
                           String categoryId, String keyword);

        Sku insertSku(Sku sku);

        Optional<Sku> findSku(String skuId, String appId, String tenantId);

        Optional<Sku> findSkuByCode(String appId, String tenantId, String skuCode);

        List<Sku> listSkusByProduct(String productId, String appId, String tenantId);

        void updateSku(Sku sku, Long expectedVersion);

        long countActiveSkus(String productId, String appId, String tenantId);

        void insertMedia(ProductMedia media);

        List<ProductMedia> listMediaByProduct(String productId, String appId, String tenantId);

        void insertAttributeValue(AttributeValue value);

        List<AttributeValue> listAttributeValues(String productId, String appId, String tenantId);
    }

    /** 价格表 / SKU 价格 / 规则与阶梯 / 规则版本。 */
    public interface PricingStore {

        PriceList insertPriceList(PriceList priceList);

        Optional<PriceList> findPriceList(String priceListId, String appId, String tenantId);

        Optional<PriceList> findPriceListByCode(String appId, String tenantId, String code);

        List<PriceList> listPriceLists(String appId, String tenantId);

        Optional<ProductPrice> findPriceByListAndSku(String appId, String tenantId,
                                                    String priceListId, String skuId);

        ProductPrice insertPrice(ProductPrice price);

        void updatePrice(ProductPrice price);

        /**
         * 查找某 SKU 当前生效的销售价（价格表启用、价格 ACTIVE、在生效窗口内）。
         * priceListCode 非空时限定价格表编码。
         */
        Optional<ProductPrice> findEffectivePriceForSku(String appId, String tenantId,
                                                         String skuId, String priceListCode, Instant now);

        /** 发布前置校验：商品下是否存在任意有效销售价。 */
        boolean existsValidSalePrice(String productId, String appId, String tenantId, Instant now);

        PriceRule insertRule(PriceRule rule);

        /** 更新 DRAFT 规则主体并整体替换阶梯。 */
        void updateRuleDraft(PriceRule rule);

        Optional<PriceRule> findRule(String ruleId, String appId, String tenantId);

        List<PriceRule> listRules(String appId, String tenantId, String status);

        void updateRuleStatus(String ruleId, String appId, String tenantId,
                              String status, Instant publishedAt, long version);

        RuleVersion insertRuleVersion(RuleVersion version);

        List<RuleVersion> listRuleVersions(String ruleId, String appId, String tenantId);
    }

    /** 服务端报价单与明细。 */
    public interface QuoteStore {

        PriceQuote insertQuote(PriceQuote quote);

        Optional<PriceQuote> findQuote(String quoteId, String appId, String tenantId);
    }

    /** 渠道授权、渠道商品、发布记录与审计日志。 */
    public interface GrantStore {

        Grant insertGrant(Grant grant);

        Optional<Grant> findGrant(String grantId, String appId, String tenantId);

        List<Grant> listGrants(String appId, String tenantId, String channelCode,
                               String targetAppId, String productId, String status);

        void updateGrantStatus(String grantId, String appId, String tenantId, String status);

        void insertPublishRecord(PublishRecord record);

        void insertAuditLog(AuditLog log);

        /** 查询商品当前各渠道有效发布状态。 */
        List<ChannelPublishState> listChannelPublishStates(String productId, String appId, String tenantId);

        /** 按 (appId, tenantId, productId, channelCode) 写入或更新渠道发布状态。 */
        void upsertChannelPublishState(ChannelPublishState state);

        /** 下架时把商品全部渠道状态置为 OFF_SHELF，避免残留渠道仍可售。 */
        void markAllChannelsOffShelf(String productId, String appId, String tenantId,
                                     long productVersion, Instant updatedAt);

        List<ChannelProduct> listChannelProducts(String appId, String tenantId,
                                                 String channelCode, String targetAppId, Instant now);
    }
}
