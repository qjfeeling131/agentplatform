package com.acme.trade.product.application;

import com.acme.trade.product.application.command.ProductCommands.AttributeCreate;
import com.acme.trade.product.application.command.ProductCommands.CategoryCreate;
import com.acme.trade.product.application.command.ProductCommands.CategoryUpdate;
import com.acme.trade.product.domain.model.ProductModels.AttributeDef;
import com.acme.trade.product.domain.model.ProductModels.Category;
import com.acme.trade.product.domain.port.ProductStores.CatalogStore;
import com.acme.trade.product.application.support.ProductPlatform;
import com.acme.trade.shared.context.AppContext;
import com.acme.trade.shared.error.BusinessException;
import com.acme.trade.shared.error.TradeErrorCode;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.List;

/**
 * 类目树与属性定义用例。
 */
@Service
public class CatalogApplicationService {

    private final CatalogStore catalogStore;
    private final ProductPlatform platform;

    public CatalogApplicationService(CatalogStore catalogStore, ProductPlatform platform) {
        this.catalogStore = catalogStore;
        this.platform = platform;
    }

    @Transactional
    public Category createCategory(AppContext ctx, CategoryCreate cmd) {
        if (cmd == null || isBlank(cmd.categoryCode()) || isBlank(cmd.categoryName())) {
            throw new BusinessException(TradeErrorCode.VALIDATION_ERROR, "categoryCode 与 categoryName 不能为空");
        }
        String parentPath = null;
        if (!isBlank(cmd.parentId())) {
            Category parent = catalogStore.findCategory(ctx.appId(), ctx.tenantId(), cmd.parentId())
                    .orElseThrow(() -> new BusinessException(TradeErrorCode.CATEGORY_NOT_FOUND,
                            "父类目不存在: " + cmd.parentId()));
            parentPath = parent.categoryPath();
        }
        Instant now = platform.now();
        String categoryId = platform.newId("CAT");
        String path = (parentPath == null ? "" : parentPath) + "/" + cmd.categoryCode();
        Category category = new Category(
                categoryId, ctx.appId(), ctx.tenantId(), blankToNull(cmd.parentId()),
                cmd.categoryCode().trim(), cmd.categoryName().trim(), path,
                cmd.sortOrder() == null ? 0 : cmd.sortOrder(),
                "ACTIVE", 0L, now, now);
        Category saved = catalogStore.insertCategory(category);
        platform.appendEvent(ctx, "CATEGORY", categoryId, "product.category.created",
                java.util.Map.of("categoryCode", saved.categoryCode(), "parentId",
                        saved.parentId() == null ? "" : saved.parentId()));
        return saved;
    }

    @Transactional
    public Category updateCategory(AppContext ctx, String categoryId, CategoryUpdate cmd) {
        Category existing = catalogStore.findCategory(ctx.appId(), ctx.tenantId(), categoryId)
                .orElseThrow(() -> new BusinessException(TradeErrorCode.CATEGORY_NOT_FOUND));
        if (cmd == null) {
            throw new BusinessException(TradeErrorCode.VALIDATION_ERROR, "请求体不能为空");
        }

        String newParentId = cmd.parentId() == null ? existing.parentId() : blankToNull(cmd.parentId());
        if (newParentId != null) {
            if (newParentId.equals(categoryId)) {
                throw new BusinessException(TradeErrorCode.CATEGORY_CYCLE_DETECTED, "类目不能以自身为父级");
            }
            Category newParent = catalogStore.findCategory(ctx.appId(), ctx.tenantId(), newParentId)
                    .orElseThrow(() -> new BusinessException(TradeErrorCode.CATEGORY_NOT_FOUND,
                            "父类目不存在: " + newParentId));
            // 沿父链向上遍历，若再次遇到当前类目则说明新父级是自己的子孙，成环。
            String cursor = newParent.parentId();
            int guard = 0;
            while (cursor != null && guard++ < 10_000) {
                if (cursor.equals(categoryId)) {
                    throw new BusinessException(TradeErrorCode.CATEGORY_CYCLE_DETECTED,
                            "把类目挂载到其子孙节点会形成环");
                }
                String next = catalogStore.findCategory(ctx.appId(), ctx.tenantId(), cursor)
                        .map(Category::parentId).orElse(null);
                cursor = next;
            }
        }

        String name = cmd.categoryName() == null ? existing.categoryName() : cmd.categoryName().trim();
        int sortOrder = cmd.sortOrder() == null ? existing.sortOrder() : cmd.sortOrder();
        String path = existing.categoryPath();
        if (newParentId != null) {
            String parentPath = catalogStore.findCategory(ctx.appId(), ctx.tenantId(), newParentId)
                    .map(Category::categoryPath).orElse("");
            path = parentPath + "/" + existing.categoryCode();
        } else if (existing.parentId() != null) {
            path = "/" + existing.categoryCode();
        }
        Category updated = new Category(
                existing.categoryId(), existing.appId(), existing.tenantId(), newParentId,
                existing.categoryCode(), name, path, sortOrder, existing.status(),
                existing.version(), existing.createdAt(), platform.now());
        catalogStore.updateCategory(updated, cmd.version());
        return catalogStore.findCategory(ctx.appId(), ctx.tenantId(), categoryId).orElseThrow();
    }

    @Transactional(readOnly = true)
    public List<Category> listCategories(AppContext ctx, String parentId) {
        return catalogStore.listCategories(ctx.appId(), ctx.tenantId(), parentId);
    }

    @Transactional(readOnly = true)
    public Category getCategory(AppContext ctx, String categoryId) {
        return catalogStore.findCategory(ctx.appId(), ctx.tenantId(), categoryId)
                .orElseThrow(() -> new BusinessException(TradeErrorCode.CATEGORY_NOT_FOUND));
    }

    @Transactional
    public AttributeDef createAttribute(AppContext ctx, AttributeCreate cmd) {
        if (cmd == null || isBlank(cmd.attributeCode()) || isBlank(cmd.attributeName())) {
            throw new BusinessException(TradeErrorCode.VALIDATION_ERROR,
                    "attributeCode 与 attributeName 不能为空");
        }
        if (catalogStore.findAttributeByCode(ctx.appId(), ctx.tenantId(), cmd.attributeCode()).isPresent()) {
            throw new BusinessException(TradeErrorCode.VALIDATION_ERROR,
                    "属性编码已存在: " + cmd.attributeCode());
        }
        Instant now = platform.now();
        AttributeDef attribute = new AttributeDef(
                platform.newId("ATT"), ctx.appId(), ctx.tenantId(),
                cmd.attributeCode().trim(), cmd.attributeName().trim(),
                cmd.valueType() == null || cmd.valueType().isBlank() ? "STRING" : cmd.valueType(),
                cmd.scope() == null || cmd.scope().isBlank() ? "PRODUCT" : cmd.scope(),
                Boolean.TRUE.equals(cmd.required()),
                cmd.options() == null ? null : platform.toJson(cmd.options()),
                "ACTIVE", 0L, now, now);
        return catalogStore.insertAttribute(attribute);
    }

    @Transactional(readOnly = true)
    public List<AttributeDef> listAttributes(AppContext ctx) {
        return catalogStore.listAttributes(ctx.appId(), ctx.tenantId());
    }

    private static boolean isBlank(String s) {
        return s == null || s.isBlank();
    }

    private static String blankToNull(String s) {
        return s == null || s.isBlank() ? null : s.trim();
    }
}
