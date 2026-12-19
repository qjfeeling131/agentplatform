package com.acme.trade.product.application;

import com.acme.trade.product.application.command.ProductCommands.AttributeInput;
import com.acme.trade.product.application.command.ProductCommands.LifecycleCommand;
import com.acme.trade.product.application.command.ProductCommands.MediaInput;
import com.acme.trade.product.application.command.ProductCommands.ProductCreate;
import com.acme.trade.product.application.command.ProductCommands.ProductUpdate;
import com.acme.trade.product.application.command.ProductCommands.SkuCreate;
import com.acme.trade.product.application.command.ProductCommands.SkuUpdate;
import com.acme.trade.product.application.support.ProductPlatform;
import com.acme.trade.product.application.view.ProductViews.AttributeView;
import com.acme.trade.product.application.view.ProductViews.PageView;
import com.acme.trade.product.application.view.ProductViews.ProductDetail;
import com.acme.trade.product.domain.model.ProductModels.AttributeValue;
import com.acme.trade.product.domain.model.ProductModels.AuditLog;
import com.acme.trade.product.domain.model.ProductModels.ChannelPublishState;
import com.acme.trade.product.domain.model.ProductModels.Product;
import com.acme.trade.product.domain.model.ProductModels.ProductMedia;
import com.acme.trade.product.domain.model.ProductModels.PublishRecord;
import com.acme.trade.product.domain.model.ProductModels.Sku;
import com.acme.trade.product.domain.model.ProductStatus;
import com.acme.trade.product.domain.port.ProductStores.CatalogStore;
import com.acme.trade.product.domain.port.ProductStores.GrantStore;
import com.acme.trade.product.domain.port.ProductStores.PricingStore;
import com.acme.trade.product.domain.port.ProductStores.ProductStore;
import com.acme.trade.product.domain.service.ProductStateMachine;
import com.acme.trade.shared.context.AppContext;
import com.acme.trade.shared.error.BusinessException;
import com.acme.trade.shared.error.TradeErrorCode;
import com.acme.trade.shared.idempotency.IdempotencyRecord;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * 商品 SPU / SKU 与生命周期用例。
 *
 * <p>创建商品强制幂等键：同键同体重放返回同一商品视图；同键不同体抛 IDEMPOTENCY_KEY_REUSED。
 * 生命周期动作在同一事务内完成状态更新、发布记录、审计日志与 Outbox 事件。</p>
 */
@Service
public class ProductApplicationService {

    public static final String IDEM_SCOPE_PRODUCT_CREATE = "PRODUCT_CREATE";

    private final ProductStore productStore;
    private final CatalogStore catalogStore;
    private final PricingStore pricingStore;
    private final GrantStore grantStore;
    private final ProductPlatform platform;
    private final boolean requirePriceOnPublish;

    public ProductApplicationService(ProductStore productStore,
                                     CatalogStore catalogStore,
                                     PricingStore pricingStore,
                                     GrantStore grantStore,
                                     ProductPlatform platform,
                                     @Value("${product.publish.require-price:true}") boolean requirePriceOnPublish) {
        this.productStore = productStore;
        this.catalogStore = catalogStore;
        this.pricingStore = pricingStore;
        this.grantStore = grantStore;
        this.platform = platform;
        this.requirePriceOnPublish = requirePriceOnPublish;
    }

    // ============================ 商品 SPU ============================

    @Transactional
    public ProductDetail createProduct(AppContext ctx, ProductCreate cmd, String rawBodyHash,
                                       String idempotencyKey, String operator) {
        if (idempotencyKey == null || idempotencyKey.isBlank()) {
            throw new BusinessException(TradeErrorCode.VALIDATION_ERROR,
                    "创建商品必须携带 Idempotency-Key 请求头");
        }
        if (cmd == null || isBlank(cmd.name())) {
            throw new BusinessException(TradeErrorCode.VALIDATION_ERROR, "商品名称 name 不能为空");
        }

        // 1) 幂等重放：先查记录，命中则比对指纹并直接回查同一资源。
        IdempotencyRecord existing = platform.findIdempotency(IDEM_SCOPE_PRODUCT_CREATE, ctx, idempotencyKey)
                .orElse(null);
        if (existing != null) {
            if (!existing.requestHash().equals(rawBodyHash)) {
                throw new BusinessException(TradeErrorCode.IDEMPOTENCY_KEY_REUSED,
                        "相同 Idempotency-Key 的请求体与首次请求不一致");
            }
            return getProductDetail(ctx, existing.resourceNo());
        }

        // 2) 类目校验。
        if (!isBlank(cmd.categoryId())
                && catalogStore.findCategory(ctx.appId(), ctx.tenantId(), cmd.categoryId()).isEmpty()) {
            throw new BusinessException(TradeErrorCode.CATEGORY_NOT_FOUND, "类目不存在: " + cmd.categoryId());
        }

        // 3) 落 SPU。
        Instant now = platform.now();
        String productId = platform.newId("PRD");
        String productNo = isBlank(cmd.productNo()) ? productId : cmd.productNo().trim();
        Product product = new Product(
                productId, ctx.appId(), ctx.tenantId(), productNo, cmd.name().trim(), cmd.description(),
                isBlank(cmd.productType()) ? "PHYSICAL" : cmd.productType(),
                blankToNull(cmd.categoryId()), blankToNull(cmd.brandName()),
                ProductStatus.DRAFT.name(), operator, operator, 0L, now, now);
        productStore.insertProduct(product);

        // 4) 可选属性 / 媒体 / 草稿 SKU。
        if (cmd.attributes() != null) {
            for (AttributeInput input : cmd.attributes()) {
                String code = input.attributeCode();
                String attributeId = input.attributeId();
                if ((code == null || code.isBlank()) && attributeId != null) {
                    code = catalogStore.listAttributes(ctx.appId(), ctx.tenantId()).stream()
                            .filter(a -> a.attributeId().equals(attributeId))
                            .map(a -> a.attributeCode()).findFirst().orElse(null);
                }
                if (code == null || code.isBlank()) {
                    throw new BusinessException(TradeErrorCode.VALIDATION_ERROR,
                            "商品属性必须提供 attributeCode 或可识别的 attributeId");
                }
                productStore.insertAttributeValue(new AttributeValue(
                        ctx.appId(), ctx.tenantId(), productId, attributeId, code,
                        input.value(), now, now));
            }
        }
        if (cmd.media() != null) {
            int sort = 0;
            for (MediaInput m : cmd.media()) {
                if (m == null || isBlank(m.storageKey())) {
                    throw new BusinessException(TradeErrorCode.VALIDATION_ERROR, "媒体 storageKey 不能为空");
                }
                productStore.insertMedia(new ProductMedia(
                        platform.newId("MED"), ctx.appId(), ctx.tenantId(), productId, null,
                        m.mediaType() == null ? "IMAGE" : m.mediaType(), m.storageKey(), m.fileName(),
                        m.contentType(), m.fileSize(),
                        m.sortOrder() == null ? sort : m.sortOrder(),
                        Boolean.TRUE.equals(m.primary()), now));
                sort++;
            }
        }
        if (cmd.skus() != null) {
            for (SkuCreate skuCmd : cmd.skus()) {
                createSkuInternal(ctx, productId, skuCmd);
            }
        }

        // 5) 同事务写幂等记录与 Outbox 事件。
        platform.saveIdempotency(IDEM_SCOPE_PRODUCT_CREATE, ctx, idempotencyKey, rawBodyHash, productId);
        platform.appendEvent(ctx, "PRODUCT", productId, "product.created", Map.of(
                "productNo", productNo, "name", product.name(), "status", product.status()));

        return getProductDetail(ctx, productId);
    }

    @Transactional(readOnly = true)
    public ProductDetail getProductDetail(AppContext ctx, String productId) {
        Product product = requireProduct(ctx, productId);
        List<Sku> skus = productStore.listSkusByProduct(productId, ctx.appId(), ctx.tenantId());
        List<ProductMedia> media = productStore.listMediaByProduct(productId, ctx.appId(), ctx.tenantId());
        List<AttributeView> attributes = new ArrayList<>();
        for (AttributeValue value : productStore.listAttributeValues(productId, ctx.appId(), ctx.tenantId())) {
            String name = catalogStore.findAttributeByCode(ctx.appId(), ctx.tenantId(), value.attributeCode())
                    .map(a -> a.attributeName()).orElse(value.attributeCode());
            attributes.add(new AttributeView(value.attributeId(), value.attributeCode(), name, value.value()));
        }
        return new ProductDetail(
                product.productId(), product.productNo(), product.name(), product.description(),
                product.productType(), product.categoryId(), product.brandName(), product.status(),
                product.version(), product.createdBy(), product.updatedBy(),
                product.createdAt(), product.updatedAt(), skus, attributes, media);
    }

    @Transactional(readOnly = true)
    public PageView<Product> searchProducts(AppContext ctx, int page, int size,
                                            String status, String categoryId, String keyword) {
        int normalizedPage = Math.max(page, 0);
        int normalizedSize = Math.min(Math.max(size, 1), 100);
        long offset = (long) normalizedPage * normalizedSize;
        List<Product> items = productStore.searchProducts(ctx.appId(), ctx.tenantId(),
                blankToNull(status), blankToNull(categoryId), blankToNull(keyword),
                normalizedSize, offset);
        long total = productStore.countProducts(ctx.appId(), ctx.tenantId(),
                blankToNull(status), blankToNull(categoryId), blankToNull(keyword));
        return new PageView<>(items, normalizedPage, normalizedSize, total);
    }

    @Transactional
    public ProductDetail updateProduct(AppContext ctx, String productId, ProductUpdate cmd) {
        Product existing = requireProduct(ctx, productId);
        if (ProductStatus.PUBLISHED.name().equals(existing.status())) {
            throw new BusinessException(TradeErrorCode.PRODUCT_STATE_INVALID,
                    "已发布商品不能直接修改，请先下架或通过新版本重新审核");
        }
        if (cmd == null) {
            throw new BusinessException(TradeErrorCode.VALIDATION_ERROR, "请求体不能为空");
        }
        if (!isBlank(cmd.categoryId())
                && catalogStore.findCategory(ctx.appId(), ctx.tenantId(), cmd.categoryId()).isEmpty()) {
            throw new BusinessException(TradeErrorCode.CATEGORY_NOT_FOUND, "类目不存在: " + cmd.categoryId());
        }
        Product updated = new Product(
                existing.productId(), existing.appId(), existing.tenantId(), existing.productNo(),
                cmd.name() == null ? existing.name() : cmd.name().trim(),
                cmd.description() == null ? existing.description() : cmd.description(),
                existing.productType(),
                cmd.categoryId() == null ? existing.categoryId() : blankToNull(cmd.categoryId()),
                cmd.brandName() == null ? existing.brandName() : cmd.brandName(),
                existing.status(), existing.createdBy(), ctx.traceId(),
                existing.version(), existing.createdAt(), platform.now());
        productStore.updateProductBasic(updated, cmd.version());
        return getProductDetail(ctx, productId);
    }

    // ============================ SKU ============================

    @Transactional
    public Sku createSku(AppContext ctx, String productId, SkuCreate cmd) {
        requireProduct(ctx, productId);
        return createSkuInternal(ctx, productId, cmd);
    }

    private Sku createSkuInternal(AppContext ctx, String productId, SkuCreate cmd) {
        if (cmd == null || isBlank(cmd.skuCode()) || isBlank(cmd.skuName())) {
            throw new BusinessException(TradeErrorCode.VALIDATION_ERROR, "skuCode 与 skuName 不能为空");
        }
        String skuCode = cmd.skuCode().trim();
        if (productStore.findSkuByCode(ctx.appId(), ctx.tenantId(), skuCode).isPresent()) {
            throw new BusinessException(TradeErrorCode.SKU_CODE_DUPLICATED);
        }
        Instant now = platform.now();
        Sku sku = new Sku(
                platform.newId("SKU"), ctx.appId(), ctx.tenantId(), productId, skuCode,
                cmd.skuName().trim(), blankToNull(cmd.barcode()),
                cmd.specs() == null ? Map.of() : cmd.specs(), "ACTIVE",
                cmd.weightGram(), 0L, now, now);
        return productStore.insertSku(sku);
    }

    @Transactional(readOnly = true)
    public Sku getSku(AppContext ctx, String skuId) {
        return productStore.findSku(skuId, ctx.appId(), ctx.tenantId())
                .orElseThrow(() -> new BusinessException(TradeErrorCode.SKU_NOT_FOUND));
    }

    @Transactional
    public Sku updateSku(AppContext ctx, String skuId, SkuUpdate cmd) {
        Sku existing = productStore.findSku(skuId, ctx.appId(), ctx.tenantId())
                .orElseThrow(() -> new BusinessException(TradeErrorCode.SKU_NOT_FOUND));
        Product parent = requireProduct(ctx, existing.productId());
        if (ProductStatus.PUBLISHED.name().equals(parent.status())) {
            throw new BusinessException(TradeErrorCode.PRODUCT_STATE_INVALID,
                    "已发布商品的 SKU 不能直接修改，请先下架或通过新版本重新审核");
        }
        if (cmd == null) {
            throw new BusinessException(TradeErrorCode.VALIDATION_ERROR, "请求体不能为空");
        }
        Sku updated = new Sku(
                existing.skuId(), existing.appId(), existing.tenantId(), existing.productId(),
                existing.skuCode(),
                cmd.skuName() == null ? existing.skuName() : cmd.skuName().trim(),
                cmd.barcode() == null ? existing.barcode() : blankToNull(cmd.barcode()),
                cmd.specs() == null ? existing.specs() : cmd.specs(),
                existing.status(),
                cmd.weightGram() == null ? existing.weightGram() : cmd.weightGram(),
                existing.version(), existing.createdAt(), platform.now());
        productStore.updateSku(updated, cmd.version());
        return productStore.findSku(skuId, ctx.appId(), ctx.tenantId()).orElseThrow();
    }

    // ============================ 生命周期 ============================

    @Transactional
    public ProductDetail transition(AppContext ctx, String productId, String action,
                                    LifecycleCommand command, String operator) {
        Product product = requireProduct(ctx, productId);
        ProductStatus current = ProductStatus.valueOf(product.status());
        ProductStatus target = mapActionTarget(action);
        ProductStateMachine.requireTransition(current, target);

        List<String> publishChannels = target == ProductStatus.PUBLISHED
                ? normalizeChannels(command) : List.of();
        List<String> offShelfChannels = target == ProductStatus.UNPUBLISHED
                ? activeChannelCodes(ctx, productId) : List.of();

        if (target == ProductStatus.PUBLISHED) {
            assertPublishReady(ctx, product);
            assertChannelsNotPublished(ctx, productId, publishChannels);
        }

        String comment = command == null ? null : firstNonBlank(command.comment(), command.reason());
        Instant now = platform.now();

        // 商品状态、渠道有效状态与历史记录在同一事务内更新。
        productStore.updateProductStatus(productId, ctx.appId(), ctx.tenantId(),
                target.name(), operator, product.version());
        long newVersion = product.version() + 1;

        for (String channelCode : publishChannels) {
            grantStore.upsertChannelPublishState(new ChannelPublishState(
                    ctx.appId(), ctx.tenantId(), productId, channelCode,
                    ProductStatus.PUBLISHED.name(), newVersion, now, now));
        }
        if (target == ProductStatus.UNPUBLISHED) {
            // 商品下架必须关闭全部有效渠道，不能只更新 SPU 状态而残留渠道可售状态。
            grantStore.markAllChannelsOffShelf(productId, ctx.appId(), ctx.tenantId(), newVersion, now);
        }

        platform.appendEvent(ctx, "PRODUCT", productId, eventType(action), Map.of(
                "action", action, "fromStatus", current.name(), "toStatus", target.name(),
                "operator", operator == null ? "" : operator,
                "comment", comment == null ? "" : comment));

        List<String> recordChannels = target == ProductStatus.PUBLISHED ? publishChannels
                : target == ProductStatus.UNPUBLISHED ? offShelfChannels : List.of();
        if (recordChannels.isEmpty()) {
            insertPublishRecord(ctx, productId, action, current, target, null,
                    newVersion, operator, comment, now);
        } else {
            for (String channelCode : recordChannels) {
                insertPublishRecord(ctx, productId, action, current, target, channelCode,
                        newVersion, operator, comment, now);
            }
        }

        grantStore.insertAuditLog(new AuditLog(
                platform.newId("AUD"), ctx.appId(), ctx.tenantId(), "PRODUCT", productId,
                "PRODUCT_" + action.toUpperCase().replace('-', '_'), operator,
                platform.toJson(Map.of("status", current.name(), "version", product.version())),
                platform.toJson(Map.of("status", target.name(), "version", newVersion)),
                ctx.traceId(), now));

        return getProductDetail(ctx, productId);
    }

    private void insertPublishRecord(AppContext ctx, String productId, String action,
                                     ProductStatus current, ProductStatus target, String channelCode,
                                     long productVersion, String operator, String comment, Instant now) {
        grantStore.insertPublishRecord(new PublishRecord(
                platform.newId("PUB"), ctx.appId(), ctx.tenantId(), productId, action,
                current.name(), target.name(), channelCode, productVersion, operator, comment, now));
    }

    private List<String> activeChannelCodes(AppContext ctx, String productId) {
        return grantStore.listChannelPublishStates(productId, ctx.appId(), ctx.tenantId()).stream()
                .filter(state -> ProductStatus.PUBLISHED.name().equals(state.status()))
                .map(ChannelPublishState::channelCode)
                .toList();
    }

    private void assertChannelsNotPublished(AppContext ctx, String productId, List<String> channelCodes) {
        if (channelCodes.isEmpty()) {
            return;
        }
        List<String> active = activeChannelCodes(ctx, productId);
        for (String channelCode : channelCodes) {
            if (active.contains(channelCode)) {
                throw new BusinessException(TradeErrorCode.PRODUCT_STATE_INVALID,
                        "商品已在渠道发布: " + channelCode);
            }
        }
    }

    private static List<String> normalizeChannels(LifecycleCommand command) {
        if (command == null || command.channelCodes() == null) {
            return List.of();
        }
        return command.channelCodes().stream()
                .filter(channel -> channel != null && !channel.isBlank())
                .map(String::trim)
                .distinct()
                .toList();
    }

    private void assertPublishReady(AppContext ctx, Product product) {
        // 类目和 SKU 属于结构完整性约束，不受“是否强制配价”开关影响。
        if (isBlank(product.categoryId())
                || catalogStore.findCategory(ctx.appId(), ctx.tenantId(), product.categoryId()).isEmpty()) {
            throw new BusinessException(TradeErrorCode.CATEGORY_NOT_FOUND,
                    "发布前必须挂载有效类目");
        }
        long activeSkus = productStore.countActiveSkus(product.productId(), ctx.appId(), ctx.tenantId());
        if (activeSkus <= 0) {
            throw new BusinessException(TradeErrorCode.PRODUCT_STATE_INVALID,
                    "发布前至少需要一个启用状态的 SKU");
        }
        if (!requirePriceOnPublish) {
            return;
        }
        boolean hasPrice = pricingStore.existsValidSalePrice(
                product.productId(), ctx.appId(), ctx.tenantId(), platform.now());
        if (!hasPrice) {
            throw new BusinessException(TradeErrorCode.PRICE_NOT_CONFIGURED,
                    "发布前至少需要一条生效中的销售价格");
        }
    }

    private ProductStatus mapActionTarget(String action) {
        return switch (action) {
            case "submit-review" -> ProductStatus.PENDING_REVIEW;
            case "approve" -> ProductStatus.APPROVED;
            case "reject" -> ProductStatus.REJECTED;
            case "publish" -> ProductStatus.PUBLISHED;
            case "off-shelf" -> ProductStatus.UNPUBLISHED;
            default -> throw new BusinessException(TradeErrorCode.VALIDATION_ERROR,
                    "不支持的生命周期动作: " + action);
        };
    }

    private String eventType(String action) {
        return switch (action) {
            case "submit-review" -> "product.submitted";
            case "approve" -> "product.approved";
            case "reject" -> "product.rejected";
            case "publish" -> "product.published";
            case "off-shelf" -> "product.off_shelved";
            default -> "product." + action;
        };
    }

    private Product requireProduct(AppContext ctx, String productId) {
        return productStore.findProduct(productId, ctx.appId(), ctx.tenantId())
                .orElseThrow(() -> new BusinessException(TradeErrorCode.PRODUCT_NOT_FOUND));
    }

    private static boolean isBlank(String s) {
        return s == null || s.isBlank();
    }

    private static String blankToNull(String s) {
        return s == null || s.isBlank() ? null : s.trim();
    }

    private static String firstNonBlank(String a, String b) {
        if (a != null && !a.isBlank()) {
            return a;
        }
        return b;
    }
}
