package com.acme.trade.product.infrastructure.persistence;

import com.acme.trade.product.domain.model.ProductModels.AttributeDef;
import com.acme.trade.product.domain.model.ProductModels.Category;
import com.acme.trade.product.domain.port.ProductStores.CatalogStore;
import com.acme.trade.shared.error.BusinessException;
import com.acme.trade.shared.error.TradeErrorCode;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import java.sql.Timestamp;
import java.util.List;
import java.util.Optional;

/**
 * 类目树与属性定义的 JDBC 适配器。
 */
@Repository
public class JdbcCatalogStore implements CatalogStore {

    private final JdbcTemplate jdbc;

    public JdbcCatalogStore(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    // ============================ 类目 ============================

    private static final String CATEGORY_COLUMNS = """
            category_id, app_id, tenant_id, parent_id, category_code, category_name,
            category_path, sort_order, status, version, created_at, updated_at
            """;

    @Override
    public Category insertCategory(Category c) {
        try {
            jdbc.update("""
                    INSERT INTO product_category (category_id, app_id, tenant_id, parent_id, category_code,
                        category_name, category_path, sort_order, status, version, created_at, updated_at)
                    VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                    """,
                    c.categoryId(), c.appId(), c.tenantId(), c.parentId(), c.categoryCode(),
                    c.categoryName(), c.categoryPath(), c.sortOrder(), c.status(), c.version(),
                    ts(c.createdAt()), ts(c.updatedAt()));
            return c;
        } catch (DuplicateKeyException e) {
            throw new BusinessException(TradeErrorCode.VALIDATION_ERROR, "类目编码已存在: " + c.categoryCode());
        }
    }

    @Override
    public void updateCategory(Category c, Long expectedVersion) {
        int affected;
        if (expectedVersion == null) {
            affected = jdbc.update("""
                    UPDATE product_category
                       SET parent_id = ?, category_name = ?, category_path = ?, sort_order = ?,
                           status = ?, updated_at = ?, version = version + 1
                     WHERE category_id = ? AND app_id = ? AND tenant_id = ?
                    """,
                    c.parentId(), c.categoryName(), c.categoryPath(), c.sortOrder(),
                    c.status(), ts(c.updatedAt()), c.categoryId(), c.appId(), c.tenantId());
        } else {
            affected = jdbc.update("""
                    UPDATE product_category
                       SET parent_id = ?, category_name = ?, category_path = ?, sort_order = ?,
                           status = ?, updated_at = ?, version = version + 1
                     WHERE category_id = ? AND app_id = ? AND tenant_id = ? AND version = ?
                    """,
                    c.parentId(), c.categoryName(), c.categoryPath(), c.sortOrder(),
                    c.status(), ts(c.updatedAt()), c.categoryId(), c.appId(), c.tenantId(), expectedVersion);
        }
        if (affected == 0) {
            if (findCategory(c.appId(), c.tenantId(), c.categoryId()).isEmpty()) {
                throw new BusinessException(TradeErrorCode.CATEGORY_NOT_FOUND);
            }
            throw new BusinessException(TradeErrorCode.CONCURRENT_MODIFICATION);
        }
    }

    @Override
    public Optional<Category> findCategory(String appId, String tenantId, String categoryId) {
        return jdbc.query("SELECT " + CATEGORY_COLUMNS + " FROM product_category "
                        + "WHERE category_id = ? AND app_id = ? AND tenant_id = ?",
                (rs, n) -> mapCategory(rs), categoryId, appId, tenantId).stream().findFirst();
    }

    @Override
    public List<Category> listCategories(String appId, String tenantId, String parentId) {
        if (parentId != null && !parentId.isBlank()) {
            return jdbc.query("SELECT " + CATEGORY_COLUMNS + " FROM product_category "
                            + "WHERE app_id = ? AND tenant_id = ? AND parent_id = ? ORDER BY sort_order, id",
                    (rs, n) -> mapCategory(rs), appId, tenantId, parentId);
        }
        return jdbc.query("SELECT " + CATEGORY_COLUMNS + " FROM product_category "
                        + "WHERE app_id = ? AND tenant_id = ? ORDER BY sort_order, id",
                (rs, n) -> mapCategory(rs), appId, tenantId);
    }

    private Category mapCategory(java.sql.ResultSet rs) throws java.sql.SQLException {
        return new Category(
                rs.getString("category_id"), rs.getString("app_id"), rs.getString("tenant_id"),
                rs.getString("parent_id"), rs.getString("category_code"), rs.getString("category_name"),
                rs.getString("category_path"), rs.getInt("sort_order"), rs.getString("status"),
                rs.getLong("version"), JdbcTimes.toInstant(rs, "created_at"),
                JdbcTimes.toInstant(rs, "updated_at"));
    }

    // ============================ 属性定义 ============================

    private static final String ATTR_COLUMNS = """
            attribute_id, app_id, tenant_id, attribute_code, attribute_name, value_type, scope,
            is_required, options_json, status, version, created_at, updated_at
            """;

    @Override
    public AttributeDef insertAttribute(AttributeDef a) {
        try {
            jdbc.update("""
                    INSERT INTO attribute_definition (attribute_id, app_id, tenant_id, attribute_code,
                        attribute_name, value_type, scope, is_required, options_json, status,
                        version, created_at, updated_at)
                    VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                    """,
                    a.attributeId(), a.appId(), a.tenantId(), a.attributeCode(), a.attributeName(),
                    a.valueType(), a.scope(), a.required(), a.optionsJson(), a.status(), a.version(),
                    ts(a.createdAt()), ts(a.updatedAt()));
            return a;
        } catch (DuplicateKeyException e) {
            throw new BusinessException(TradeErrorCode.VALIDATION_ERROR, "属性编码已存在: " + a.attributeCode());
        }
    }

    @Override
    public Optional<AttributeDef> findAttributeByCode(String appId, String tenantId, String attributeCode) {
        return jdbc.query("SELECT " + ATTR_COLUMNS + " FROM attribute_definition "
                        + "WHERE app_id = ? AND tenant_id = ? AND attribute_code = ?",
                (rs, n) -> mapAttribute(rs), appId, tenantId, attributeCode).stream().findFirst();
    }

    @Override
    public List<AttributeDef> listAttributes(String appId, String tenantId) {
        return jdbc.query("SELECT " + ATTR_COLUMNS + " FROM attribute_definition "
                        + "WHERE app_id = ? AND tenant_id = ? ORDER BY id",
                (rs, n) -> mapAttribute(rs), appId, tenantId);
    }

    private AttributeDef mapAttribute(java.sql.ResultSet rs) throws java.sql.SQLException {
        return new AttributeDef(
                rs.getString("attribute_id"), rs.getString("app_id"), rs.getString("tenant_id"),
                rs.getString("attribute_code"), rs.getString("attribute_name"), rs.getString("value_type"),
                rs.getString("scope"), rs.getBoolean("is_required"), rs.getString("options_json"),
                rs.getString("status"), rs.getLong("version"),
                JdbcTimes.toInstant(rs, "created_at"), JdbcTimes.toInstant(rs, "updated_at"));
    }

    private static Timestamp ts(java.time.Instant instant) {
        return JdbcTimes.toTimestamp(instant);
    }
}
