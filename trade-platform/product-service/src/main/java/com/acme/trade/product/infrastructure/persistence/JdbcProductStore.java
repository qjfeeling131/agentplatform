package com.acme.trade.product.infrastructure.persistence;

import com.acme.trade.product.domain.model.ProductModels.AttributeValue;
import com.acme.trade.product.domain.model.ProductModels.Product;
import com.acme.trade.product.domain.model.ProductModels.ProductMedia;
import com.acme.trade.product.domain.model.ProductModels.Sku;
import com.acme.trade.product.domain.port.ProductStores.ProductStore;
import com.acme.trade.shared.error.BusinessException;
import com.acme.trade.shared.error.TradeErrorCode;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import java.sql.Timestamp;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/**
 * 商品 SPU / SKU / 媒体 / 属性值的 JDBC 适配器。
 */
@Repository
public class JdbcProductStore implements ProductStore {

    private final JdbcTemplate jdbc;

    public JdbcProductStore(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    private static final String PRODUCT_COLUMNS = """
            product_id, app_id, tenant_id, product_no, name, description, product_type,
            category_id, brand_name, status, created_by, updated_by, version, created_at, updated_at
            """;

    @Override
    public Product insertProduct(Product p) {
        try {
            jdbc.update("""
                    INSERT INTO product (product_id, app_id, tenant_id, product_no, name, description,
                        product_type, category_id, brand_name, status, created_by, updated_by,
                        version, created_at, updated_at)
                    VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                    """,
                    p.productId(), p.appId(), p.tenantId(), p.productNo(), p.name(), p.description(),
                    p.productType(), p.categoryId(), p.brandName(), p.status(), p.createdBy(), p.updatedBy(),
                    p.version(), ts(p.createdAt()), ts(p.updatedAt()));
            return p;
        } catch (DuplicateKeyException e) {
            throw new BusinessException(TradeErrorCode.VALIDATION_ERROR, "商品编码已存在: " + p.productNo());
        }
    }

    @Override
    public void updateProductBasic(Product p, Long expectedVersion) {
        int affected;
        if (expectedVersion == null) {
            affected = jdbc.update("""
                    UPDATE product
                       SET name = ?, description = ?, category_id = ?, brand_name = ?,
                           updated_by = ?, updated_at = ?, version = version + 1
                     WHERE product_id = ? AND app_id = ? AND tenant_id = ?
                    """,
                    p.name(), p.description(), p.categoryId(), p.brandName(),
                    p.updatedBy(), ts(p.updatedAt()), p.productId(), p.appId(), p.tenantId());
        } else {
            affected = jdbc.update("""
                    UPDATE product
                       SET name = ?, description = ?, category_id = ?, brand_name = ?,
                           updated_by = ?, updated_at = ?, version = version + 1
                     WHERE product_id = ? AND app_id = ? AND tenant_id = ? AND version = ?
                    """,
                    p.name(), p.description(), p.categoryId(), p.brandName(),
                    p.updatedBy(), ts(p.updatedAt()), p.productId(), p.appId(), p.tenantId(), expectedVersion);
        }
        if (affected == 0) {
            if (findProduct(p.productId(), p.appId(), p.tenantId()).isEmpty()) {
                throw new BusinessException(TradeErrorCode.PRODUCT_NOT_FOUND);
            }
            throw new BusinessException(TradeErrorCode.CONCURRENT_MODIFICATION);
        }
    }

    @Override
    public void updateProductStatus(String productId, String appId, String tenantId,
                                    String status, String updatedBy, Long expectedVersion) {
        int affected;
        if (expectedVersion == null) {
            affected = jdbc.update("""
                    UPDATE product SET status = ?, updated_by = ?, updated_at = ?, version = version + 1
                     WHERE product_id = ? AND app_id = ? AND tenant_id = ?
                    """,
                    status, updatedBy, ts(java.time.Instant.now()), productId, appId, tenantId);
        } else {
            affected = jdbc.update("""
                    UPDATE product SET status = ?, updated_by = ?, updated_at = ?, version = version + 1
                     WHERE product_id = ? AND app_id = ? AND tenant_id = ? AND version = ?
                    """,
                    status, updatedBy, ts(java.time.Instant.now()), productId, appId, tenantId, expectedVersion);
        }
        if (affected == 0) {
            if (findProduct(productId, appId, tenantId).isEmpty()) {
                throw new BusinessException(TradeErrorCode.PRODUCT_NOT_FOUND);
            }
            throw new BusinessException(TradeErrorCode.CONCURRENT_MODIFICATION);
        }
    }

    @Override
    public Optional<Product> findProduct(String productId, String appId, String tenantId) {
        return jdbc.query("SELECT " + PRODUCT_COLUMNS + " FROM product "
                        + "WHERE product_id = ? AND app_id = ? AND tenant_id = ?",
                (rs, n) -> mapProduct(rs), productId, appId, tenantId).stream().findFirst();
    }

    @Override
    public Optional<Product> findProductByNo(String appId, String tenantId, String productNo) {
        return jdbc.query("SELECT " + PRODUCT_COLUMNS + " FROM product "
                        + "WHERE app_id = ? AND tenant_id = ? AND product_no = ?",
                (rs, n) -> mapProduct(rs), appId, tenantId, productNo).stream().findFirst();
    }

    @Override
    public List<Product> searchProducts(String appId, String tenantId, String status,
                                        String categoryId, String keyword, int limit, long offset) {
        Where where = buildWhere(appId, tenantId, status, categoryId, keyword);
        String sql = "SELECT " + PRODUCT_COLUMNS + " FROM product WHERE " + where.clause()
                + " ORDER BY id DESC LIMIT ? OFFSET ?";
        List<Object> args = new ArrayList<>(where.args());
        args.add(limit);
        args.add(offset);
        return jdbc.query(sql, (rs, n) -> mapProduct(rs), args.toArray());
    }

    @Override
    public long countProducts(String appId, String tenantId, String status,
                              String categoryId, String keyword) {
        Where where = buildWhere(appId, tenantId, status, categoryId, keyword);
        Long count = jdbc.queryForObject(
                "SELECT COUNT(*) FROM product WHERE " + where.clause(),
                Long.class, where.args().toArray());
        return count == null ? 0L : count;
    }

    private Where buildWhere(String appId, String tenantId, String status,
                             String categoryId, String keyword) {
        StringBuilder clause = new StringBuilder("app_id = ? AND tenant_id = ?");
        List<Object> args = new ArrayList<>();
        args.add(appId);
        args.add(tenantId);
        if (status != null && !status.isBlank()) {
            clause.append(" AND status = ?");
            args.add(status);
        }
        if (categoryId != null && !categoryId.isBlank()) {
            clause.append(" AND category_id = ?");
            args.add(categoryId);
        }
        if (keyword != null && !keyword.isBlank()) {
            clause.append(" AND (LOWER(name) LIKE ? OR LOWER(product_no) LIKE ? OR LOWER(COALESCE(description,'')) LIKE ?)");
            String like = "%" + keyword.toLowerCase() + "%";
            args.add(like);
            args.add(like);
            args.add(like);
        }
        return new Where(clause.toString(), args);
    }

    private record Where(String clause, List<Object> args) {
    }

    private Product mapProduct(java.sql.ResultSet rs) throws java.sql.SQLException {
        return new Product(
                rs.getString("product_id"), rs.getString("app_id"), rs.getString("tenant_id"),
                rs.getString("product_no"), rs.getString("name"), rs.getString("description"),
                rs.getString("product_type"), rs.getString("category_id"), rs.getString("brand_name"),
                rs.getString("status"), rs.getString("created_by"), rs.getString("updated_by"),
                rs.getLong("version"), JdbcTimes.toInstant(rs, "created_at"),
                JdbcTimes.toInstant(rs, "updated_at"));
    }

    // ============================ SKU ============================

    private static final String SKU_COLUMNS = """
            sku_id, app_id, tenant_id, product_id, sku_code, sku_name, barcode, specs_json,
            status, weight_gram, version, created_at, updated_at
            """;

    @Override
    public Sku insertSku(Sku sku) {
        try {
            jdbc.update("""
                    INSERT INTO product_sku (sku_id, app_id, tenant_id, product_id, sku_code, sku_name,
                        barcode, specs_json, status, weight_gram, version, created_at, updated_at)
                    VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                    """,
                    sku.skuId(), sku.appId(), sku.tenantId(), sku.productId(), sku.skuCode(), sku.skuName(),
                    sku.barcode(), JdbcJson.write(sku.specs()), sku.status(), sku.weightGram(),
                    sku.version(), ts(sku.createdAt()), ts(sku.updatedAt()));
            replaceSpecValues(sku);
            return sku;
        } catch (DuplicateKeyException e) {
            throw new BusinessException(TradeErrorCode.SKU_CODE_DUPLICATED);
        }
    }

    @Override
    public Optional<Sku> findSku(String skuId, String appId, String tenantId) {
        return jdbc.query("SELECT " + SKU_COLUMNS + " FROM product_sku "
                        + "WHERE sku_id = ? AND app_id = ? AND tenant_id = ?",
                (rs, n) -> mapSku(rs), skuId, appId, tenantId).stream().findFirst();
    }

    @Override
    public Optional<Sku> findSkuByCode(String appId, String tenantId, String skuCode) {
        return jdbc.query("SELECT " + SKU_COLUMNS + " FROM product_sku "
                        + "WHERE app_id = ? AND tenant_id = ? AND sku_code = ?",
                (rs, n) -> mapSku(rs), appId, tenantId, skuCode).stream().findFirst();
    }

    @Override
    public List<Sku> listSkusByProduct(String productId, String appId, String tenantId) {
        return jdbc.query("SELECT " + SKU_COLUMNS + " FROM product_sku "
                        + "WHERE product_id = ? AND app_id = ? AND tenant_id = ? ORDER BY id",
                (rs, n) -> mapSku(rs), productId, appId, tenantId);
    }

    @Override
    public void updateSku(Sku sku, Long expectedVersion) {
        int affected;
        if (expectedVersion == null) {
            affected = jdbc.update("""
                    UPDATE product_sku
                       SET sku_name = ?, barcode = ?, specs_json = ?, weight_gram = ?,
                           status = ?, updated_at = ?, version = version + 1
                     WHERE sku_id = ? AND app_id = ? AND tenant_id = ?
                    """,
                    sku.skuName(), sku.barcode(), JdbcJson.write(sku.specs()), sku.weightGram(),
                    sku.status(), ts(sku.updatedAt()), sku.skuId(), sku.appId(), sku.tenantId());
        } else {
            affected = jdbc.update("""
                    UPDATE product_sku
                       SET sku_name = ?, barcode = ?, specs_json = ?, weight_gram = ?,
                           status = ?, updated_at = ?, version = version + 1
                     WHERE sku_id = ? AND app_id = ? AND tenant_id = ? AND version = ?
                    """,
                    sku.skuName(), sku.barcode(), JdbcJson.write(sku.specs()), sku.weightGram(),
                    sku.status(), ts(sku.updatedAt()), sku.skuId(), sku.appId(), sku.tenantId(),
                    expectedVersion);
        }
        if (affected == 0) {
            if (findSku(sku.skuId(), sku.appId(), sku.tenantId()).isEmpty()) {
                throw new BusinessException(TradeErrorCode.SKU_NOT_FOUND);
            }
            throw new BusinessException(TradeErrorCode.CONCURRENT_MODIFICATION);
        }
        replaceSpecValues(sku);
    }

    @Override
    public long countActiveSkus(String productId, String appId, String tenantId) {
        Long count = jdbc.queryForObject("""
                SELECT COUNT(*) FROM product_sku
                 WHERE product_id = ? AND app_id = ? AND tenant_id = ? AND status = 'ACTIVE'
                """, Long.class, productId, appId, tenantId);
        return count == null ? 0L : count;
    }

    private void replaceSpecValues(Sku sku) {
        jdbc.update("DELETE FROM sku_spec_value WHERE app_id = ? AND tenant_id = ? AND sku_id = ?",
                sku.appId(), sku.tenantId(), sku.skuId());
        if (sku.specs() == null || sku.specs().isEmpty()) {
            return;
        }
        Timestamp now = ts(sku.updatedAt());
        sku.specs().forEach((code, value) -> jdbc.update("""
                INSERT INTO sku_spec_value (app_id, tenant_id, sku_id, attribute_code, value_text,
                    value_json, created_at)
                VALUES (?, ?, ?, ?, ?, ?, ?)
                """,
                sku.appId(), sku.tenantId(), sku.skuId(), code,
                value == null ? null : String.valueOf(value), JdbcJson.write(value), now));
    }

    private Sku mapSku(java.sql.ResultSet rs) throws java.sql.SQLException {
        return new Sku(
                rs.getString("sku_id"), rs.getString("app_id"), rs.getString("tenant_id"),
                rs.getString("product_id"), rs.getString("sku_code"), rs.getString("sku_name"),
                rs.getString("barcode"), JdbcJson.readMap(rs.getString("specs_json")),
                rs.getString("status"),
                rs.getObject("weight_gram", Long.class), rs.getLong("version"),
                JdbcTimes.toInstant(rs, "created_at"), JdbcTimes.toInstant(rs, "updated_at"));
    }

    // ============================ 媒体 / 属性值 ============================

    @Override
    public void insertMedia(ProductMedia m) {
        jdbc.update("""
                INSERT INTO product_media (media_id, app_id, tenant_id, product_id, sku_id, media_type,
                    storage_key, file_name, content_type, file_size, sort_order, is_primary, created_at)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                """,
                m.mediaId(), m.appId(), m.tenantId(), m.productId(), m.skuId(), m.mediaType(),
                m.storageKey(), m.fileName(), m.contentType(), m.fileSize(), m.sortOrder(),
                m.primary(), ts(m.createdAt()));
    }

    @Override
    public List<ProductMedia> listMediaByProduct(String productId, String appId, String tenantId) {
        return jdbc.query("""
                SELECT media_id, app_id, tenant_id, product_id, sku_id, media_type, storage_key,
                       file_name, content_type, file_size, sort_order, is_primary, created_at
                  FROM product_media
                 WHERE product_id = ? AND app_id = ? AND tenant_id = ?
                 ORDER BY sort_order, id
                """, (rs, n) -> new ProductMedia(
                rs.getString("media_id"), rs.getString("app_id"), rs.getString("tenant_id"),
                rs.getString("product_id"), rs.getString("sku_id"), rs.getString("media_type"),
                rs.getString("storage_key"), rs.getString("file_name"), rs.getString("content_type"),
                rs.getObject("file_size", Long.class), rs.getInt("sort_order"),
                rs.getBoolean("is_primary"), JdbcTimes.toInstant(rs, "created_at")),
                productId, appId, tenantId);
    }

    @Override
    public void insertAttributeValue(AttributeValue v) {
        jdbc.update("""
                INSERT INTO product_attribute_value (app_id, tenant_id, product_id, attribute_id,
                    attribute_code, value_json, created_at, updated_at)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?)
                """,
                v.appId(), v.tenantId(), v.productId(), v.attributeId(), v.attributeCode(),
                JdbcJson.write(v.value()), ts(v.createdAt()), ts(v.updatedAt()));
    }

    @Override
    public List<AttributeValue> listAttributeValues(String productId, String appId, String tenantId) {
        return jdbc.query("""
                SELECT app_id, tenant_id, product_id, attribute_id, attribute_code, value_json,
                       created_at, updated_at
                  FROM product_attribute_value
                 WHERE product_id = ? AND app_id = ? AND tenant_id = ?
                 ORDER BY id
                """, (rs, n) -> new AttributeValue(
                rs.getString("app_id"), rs.getString("tenant_id"), rs.getString("product_id"),
                rs.getString("attribute_id"), rs.getString("attribute_code"),
                JdbcJson.read(rs.getString("value_json")),
                JdbcTimes.toInstant(rs, "created_at"), JdbcTimes.toInstant(rs, "updated_at")),
                productId, appId, tenantId);
    }

    private static Timestamp ts(java.time.Instant instant) {
        return JdbcTimes.toTimestamp(instant);
    }
}
