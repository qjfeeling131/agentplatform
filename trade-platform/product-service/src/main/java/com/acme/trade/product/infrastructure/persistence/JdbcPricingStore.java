package com.acme.trade.product.infrastructure.persistence;

import com.acme.trade.product.domain.model.ProductModels.PriceList;
import com.acme.trade.product.domain.model.ProductModels.PriceRule;
import com.acme.trade.product.domain.model.ProductModels.ProductPrice;
import com.acme.trade.product.domain.model.ProductModels.RuleTier;
import com.acme.trade.product.domain.model.ProductModels.RuleVersion;
import com.acme.trade.product.domain.port.ProductStores.PricingStore;
import com.acme.trade.shared.error.BusinessException;
import com.acme.trade.shared.error.TradeErrorCode;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/**
 * 价格表 / SKU 价格 / 定价规则与阶梯 / 规则版本的 JDBC 适配器。
 */
@Repository
public class JdbcPricingStore implements PricingStore {

    private final JdbcTemplate jdbc;

    public JdbcPricingStore(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    // ============================ 价格表 ============================

    private static final String PRICE_LIST_COLUMNS = """
            price_list_id, app_id, tenant_id, price_list_code, name, currency, region_code,
            channel_code, status, valid_from, valid_to, version, created_at, updated_at
            """;

    @Override
    public PriceList insertPriceList(PriceList pl) {
        try {
            jdbc.update("""
                    INSERT INTO price_list (price_list_id, app_id, tenant_id, price_list_code, name,
                        currency, region_code, channel_code, status, valid_from, valid_to,
                        version, created_at, updated_at)
                    VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                    """,
                    pl.priceListId(), pl.appId(), pl.tenantId(), pl.code(), pl.name(), pl.currency(),
                    pl.regionCode(), pl.channelCode(), pl.status(), ts(pl.validFrom()), ts(pl.validTo()),
                    pl.version(), ts(pl.createdAt()), ts(pl.updatedAt()));
            return pl;
        } catch (DuplicateKeyException e) {
            throw new BusinessException(TradeErrorCode.VALIDATION_ERROR, "价格表编码已存在: " + pl.code());
        }
    }

    @Override
    public Optional<PriceList> findPriceList(String priceListId, String appId, String tenantId) {
        return jdbc.query("SELECT " + PRICE_LIST_COLUMNS + " FROM price_list "
                        + "WHERE price_list_id = ? AND app_id = ? AND tenant_id = ?",
                (rs, n) -> mapPriceList(rs), priceListId, appId, tenantId).stream().findFirst();
    }

    @Override
    public Optional<PriceList> findPriceListByCode(String appId, String tenantId, String code) {
        return jdbc.query("SELECT " + PRICE_LIST_COLUMNS + " FROM price_list "
                        + "WHERE app_id = ? AND tenant_id = ? AND price_list_code = ?",
                (rs, n) -> mapPriceList(rs), appId, tenantId, code).stream().findFirst();
    }

    @Override
    public List<PriceList> listPriceLists(String appId, String tenantId) {
        return jdbc.query("SELECT " + PRICE_LIST_COLUMNS + " FROM price_list "
                        + "WHERE app_id = ? AND tenant_id = ? ORDER BY id DESC",
                (rs, n) -> mapPriceList(rs), appId, tenantId);
    }

    private PriceList mapPriceList(java.sql.ResultSet rs) throws java.sql.SQLException {
        return new PriceList(
                rs.getString("price_list_id"), rs.getString("app_id"), rs.getString("tenant_id"),
                rs.getString("price_list_code"), rs.getString("name"), rs.getString("currency"),
                rs.getString("region_code"), rs.getString("channel_code"), rs.getString("status"),
                JdbcTimes.toInstant(rs, "valid_from"), JdbcTimes.toInstant(rs, "valid_to"),
                rs.getLong("version"), JdbcTimes.toInstant(rs, "created_at"),
                JdbcTimes.toInstant(rs, "updated_at"));
    }

    // ============================ SKU 价格 ============================

    private static final String PRICE_COLUMNS = """
            price_id, app_id, tenant_id, price_list_id, sku_id, product_id, currency,
            base_price, list_price, sale_price, unit_price, price_type, effective_from, effective_to,
            status, version, created_at, updated_at
            """;

    @Override
    public Optional<ProductPrice> findPriceByListAndSku(String appId, String tenantId,
                                                        String priceListId, String skuId) {
        return jdbc.query("SELECT " + PRICE_COLUMNS + " FROM product_price "
                        + "WHERE app_id = ? AND tenant_id = ? AND price_list_id = ? AND sku_id = ?",
                (rs, n) -> mapPrice(rs), appId, tenantId, priceListId, skuId).stream().findFirst();
    }

    @Override
    public ProductPrice insertPrice(ProductPrice p) {
        jdbc.update("""
                INSERT INTO product_price (price_id, app_id, tenant_id, price_list_id, sku_id, product_id,
                    currency, base_price, list_price, sale_price, unit_price, price_type,
                    effective_from, effective_to, status, version, created_at, updated_at)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                """,
                p.priceId(), p.appId(), p.tenantId(), p.priceListId(), p.skuId(), p.productId(),
                p.currency(), p.basePrice(), p.listPrice(), p.salePrice(), p.unitPrice(), p.priceType(),
                ts(p.effectiveFrom()), ts(p.effectiveTo()), p.status(), p.version(),
                ts(p.createdAt()), ts(p.updatedAt()));
        return p;
    }

    @Override
    public void updatePrice(ProductPrice p) {
        jdbc.update("""
                UPDATE product_price
                   SET product_id = ?, currency = ?, base_price = ?, list_price = ?, sale_price = ?,
                       unit_price = ?, price_type = ?, effective_from = ?, effective_to = ?,
                       status = ?, updated_at = ?, version = version + 1
                 WHERE price_id = ? AND app_id = ? AND tenant_id = ?
                """,
                p.productId(), p.currency(), p.basePrice(), p.listPrice(), p.salePrice(),
                p.unitPrice(), p.priceType(), ts(p.effectiveFrom()), ts(p.effectiveTo()),
                p.status(), ts(p.updatedAt()), p.priceId(), p.appId(), p.tenantId());
    }

    @Override
    public Optional<ProductPrice> findEffectivePriceForSku(String appId, String tenantId,
                                                            String skuId, String priceListCode, Instant now) {
        StringBuilder sql = new StringBuilder("""
                SELECT pp.price_id, pp.app_id, pp.tenant_id, pp.price_list_id, pp.sku_id, pp.product_id,
                       pp.currency, pp.base_price, pp.list_price, pp.sale_price, pp.unit_price, pp.price_type,
                       pp.effective_from, pp.effective_to, pp.status, pp.version, pp.created_at, pp.updated_at
                  FROM product_price pp
                  JOIN price_list pl
                    ON pl.price_list_id = pp.price_list_id
                   AND pl.app_id = pp.app_id AND pl.tenant_id = pp.tenant_id
                 WHERE pp.app_id = ? AND pp.tenant_id = ? AND pp.sku_id = ?
                   AND pp.status = 'ACTIVE' AND pl.status IN ('ACTIVE','PUBLISHED')
                   AND (pp.effective_from IS NULL OR pp.effective_from <= ?)
                   AND (pp.effective_to IS NULL OR pp.effective_to > ?)
                   AND (pl.valid_from IS NULL OR pl.valid_from <= ?)
                   AND (pl.valid_to IS NULL OR pl.valid_to > ?)
                """);
        List<Object> args = new ArrayList<>();
        args.add(appId);
        args.add(tenantId);
        args.add(skuId);
        Timestamp t = ts(now);
        args.add(t);
        args.add(t);
        args.add(t);
        args.add(t);
        if (priceListCode != null && !priceListCode.isBlank()) {
            sql.append(" AND pl.price_list_code = ?");
            args.add(priceListCode);
        }
        sql.append(" ORDER BY pp.updated_at DESC, pp.id DESC LIMIT 1");
        return jdbc.query(sql.toString(), (rs, n) -> mapPrice(rs), args.toArray()).stream().findFirst();
    }

    @Override
    public boolean existsValidSalePrice(String productId, String appId, String tenantId, Instant now) {
        Timestamp t = ts(now);
        Long count = jdbc.queryForObject("""
                SELECT COUNT(*)
                  FROM product_price pp
                  JOIN price_list pl
                    ON pl.price_list_id = pp.price_list_id
                   AND pl.app_id = pp.app_id AND pl.tenant_id = pp.tenant_id
                 WHERE pp.app_id = ? AND pp.tenant_id = ? AND pp.product_id = ?
                   AND pp.status = 'ACTIVE' AND pl.status IN ('ACTIVE','PUBLISHED')
                   AND (pp.effective_from IS NULL OR pp.effective_from <= ?)
                   AND (pp.effective_to IS NULL OR pp.effective_to > ?)
                   AND (pl.valid_from IS NULL OR pl.valid_from <= ?)
                   AND (pl.valid_to IS NULL OR pl.valid_to > ?)
                """, Long.class, appId, tenantId, productId, t, t, t, t);
        return count != null && count > 0;
    }

    private ProductPrice mapPrice(java.sql.ResultSet rs) throws java.sql.SQLException {
        return new ProductPrice(
                rs.getString("price_id"), rs.getString("app_id"), rs.getString("tenant_id"),
                rs.getString("price_list_id"), rs.getString("sku_id"), rs.getString("product_id"),
                rs.getString("currency"), rs.getLong("base_price"),
                rs.getObject("list_price", Long.class), rs.getObject("sale_price", Long.class),
                rs.getLong("unit_price"), rs.getString("price_type"),
                JdbcTimes.toInstant(rs, "effective_from"), JdbcTimes.toInstant(rs, "effective_to"),
                rs.getString("status"), rs.getLong("version"),
                JdbcTimes.toInstant(rs, "created_at"), JdbcTimes.toInstant(rs, "updated_at"));
    }

    // ============================ 定价规则 ============================

    private static final String RULE_COLUMNS = """
            rule_id, app_id, tenant_id, price_list_id, rule_code, name, rule_type, priority,
            specificity, conditions_json, actions_json, status, version, effective_from, effective_to,
            published_at, created_by, created_at, updated_at
            """;

    @Override
    @Transactional
    public PriceRule insertRule(PriceRule rule) {
        try {
            jdbc.update("""
                    INSERT INTO price_rule (rule_id, app_id, tenant_id, price_list_id, rule_code, name,
                        rule_type, priority, specificity, conditions_json, actions_json, status, version,
                        effective_from, effective_to, published_at, created_by, created_at, updated_at)
                    VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                    """,
                    rule.ruleId(), rule.appId(), rule.tenantId(), rule.priceListId(), rule.ruleCode(),
                    rule.name(), rule.ruleType(), rule.priority(), rule.specificity(),
                    JdbcJson.write(rule.conditions()), JdbcJson.write(rule.actions()),
                    rule.status(), rule.version(), ts(rule.effectiveFrom()), ts(rule.effectiveTo()),
                    ts(rule.publishedAt()), rule.createdBy(), ts(rule.createdAt()), ts(rule.updatedAt()));
        } catch (DuplicateKeyException e) {
            throw new BusinessException(TradeErrorCode.VALIDATION_ERROR, "规则编码+版本已存在: " + rule.ruleCode());
        }
        insertTiers(rule.appId(), rule.tenantId(), rule.tiers());
        return rule;
    }

    @Override
    @Transactional
    public void updateRuleDraft(PriceRule rule) {
        int affected = jdbc.update("""
                UPDATE price_rule
                   SET price_list_id = ?, name = ?, rule_type = ?, priority = ?, specificity = ?,
                       conditions_json = ?, actions_json = ?, effective_from = ?, effective_to = ?,
                       updated_at = ?, version = version + 1
                 WHERE rule_id = ? AND app_id = ? AND tenant_id = ? AND status = 'DRAFT'
                """,
                rule.priceListId(), rule.name(), rule.ruleType(), rule.priority(), rule.specificity(),
                JdbcJson.write(rule.conditions()), JdbcJson.write(rule.actions()),
                ts(rule.effectiveFrom()), ts(rule.effectiveTo()), ts(rule.updatedAt()),
                rule.ruleId(), rule.appId(), rule.tenantId());
        if (affected == 0) {
            throw new BusinessException(TradeErrorCode.PRODUCT_STATE_INVALID, "仅 DRAFT 规则可修改或规则不存在");
        }
        jdbc.update("DELETE FROM price_rule_tier WHERE rule_id = ? AND app_id = ? AND tenant_id = ?",
                rule.ruleId(), rule.appId(), rule.tenantId());
        insertTiers(rule.appId(), rule.tenantId(), rule.tiers());
    }

    @Override
    public Optional<PriceRule> findRule(String ruleId, String appId, String tenantId) {
        Optional<PriceRule> rule = jdbc.query("SELECT " + RULE_COLUMNS + " FROM price_rule "
                        + "WHERE rule_id = ? AND app_id = ? AND tenant_id = ?",
                (rs, n) -> mapRuleRow(rs), ruleId, appId, tenantId).stream().findFirst();
        return rule.map(this::withTiers);
    }

    @Override
    public List<PriceRule> listRules(String appId, String tenantId, String status) {
        String sql = "SELECT " + RULE_COLUMNS + " FROM price_rule WHERE app_id = ? AND tenant_id = ?";
        List<Object> args = new ArrayList<>();
        args.add(appId);
        args.add(tenantId);
        if (status != null && !status.isBlank()) {
            sql += " AND status = ?";
            args.add(status);
        }
        sql += " ORDER BY priority DESC, id DESC";
        List<PriceRule> rules = jdbc.query(sql, (rs, n) -> mapRuleRow(rs), args.toArray());
        return rules.stream().map(this::withTiers).toList();
    }

    @Override
    public void updateRuleStatus(String ruleId, String appId, String tenantId,
                                 String status, Instant publishedAt, long version) {
        jdbc.update("""
                UPDATE price_rule
                   SET status = ?, published_at = ?, version = ?, updated_at = ?
                 WHERE rule_id = ? AND app_id = ? AND tenant_id = ?
                """,
                status, ts(publishedAt), version, ts(Instant.now()), ruleId, appId, tenantId);
    }

    private void insertTiers(String appId, String tenantId, List<RuleTier> tiers) {
        if (tiers == null) {
            return;
        }
        for (RuleTier t : tiers) {
            jdbc.update("""
                    INSERT INTO price_rule_tier (tier_id, app_id, tenant_id, rule_id, min_qty, max_qty,
                        calculation_type, price_amount, discount_bps, unit_discount, created_at)
                    VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                    """,
                    t.tierId(), appId, tenantId, t.ruleId(),
                    t.minQty(), t.maxQty(), t.calculationType(), t.priceAmount(),
                    t.discountBps(), t.unitDiscount(), ts(Instant.now()));
        }
    }

    private PriceRule withTiers(PriceRule rule) {
        List<RuleTier> tiers = jdbc.query("""
                SELECT tier_id, rule_id, min_qty, max_qty, calculation_type, price_amount,
                       discount_bps, unit_discount
                  FROM price_rule_tier
                 WHERE rule_id = ? AND app_id = ? AND tenant_id = ?
                 ORDER BY min_qty, id
                """, (rs, n) -> new RuleTier(
                rs.getString("tier_id"), rs.getString("rule_id"), rs.getLong("min_qty"),
                rs.getObject("max_qty", Long.class), rs.getString("calculation_type"),
                rs.getObject("price_amount", Long.class), rs.getObject("discount_bps", Integer.class),
                rs.getObject("unit_discount", Long.class)),
                rule.ruleId(), rule.appId(), rule.tenantId());
        return new PriceRule(rule.ruleId(), rule.appId(), rule.tenantId(), rule.priceListId(),
                rule.ruleCode(), rule.name(), rule.ruleType(), rule.priority(), rule.specificity(),
                rule.conditions(), rule.actions(), tiers, rule.status(), rule.version(),
                rule.effectiveFrom(), rule.effectiveTo(), rule.publishedAt(), rule.createdBy(),
                rule.createdAt(), rule.updatedAt());
    }

    private PriceRule mapRuleRow(java.sql.ResultSet rs) throws java.sql.SQLException {
        return new PriceRule(
                rs.getString("rule_id"), rs.getString("app_id"), rs.getString("tenant_id"),
                rs.getString("price_list_id"), rs.getString("rule_code"), rs.getString("name"),
                rs.getString("rule_type"), rs.getInt("priority"), rs.getInt("specificity"),
                JdbcJson.readMap(rs.getString("conditions_json")),
                JdbcJson.readMap(rs.getString("actions_json")),
                List.of(), rs.getString("status"), rs.getLong("version"),
                JdbcTimes.toInstant(rs, "effective_from"), JdbcTimes.toInstant(rs, "effective_to"),
                JdbcTimes.toInstant(rs, "published_at"), rs.getString("created_by"),
                JdbcTimes.toInstant(rs, "created_at"), JdbcTimes.toInstant(rs, "updated_at"));
    }

    // ============================ 规则版本快照 ============================

    @Override
    public RuleVersion insertRuleVersion(RuleVersion v) {
        jdbc.update("""
                INSERT INTO price_rule_version (version_id, app_id, tenant_id, rule_id, rule_code,
                    version_no, rule_snapshot, tiers_snapshot, published_by, published_at, created_at)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                """,
                v.versionId(), v.appId(), v.tenantId(), v.ruleId(), v.ruleCode(), v.versionNo(),
                v.ruleSnapshot(), v.tiersSnapshot(), v.publishedBy(),
                ts(v.publishedAt()), ts(v.createdAt()));
        return v;
    }

    @Override
    public List<RuleVersion> listRuleVersions(String ruleId, String appId, String tenantId) {
        return jdbc.query("""
                SELECT version_id, app_id, tenant_id, rule_id, rule_code, version_no, rule_snapshot,
                       tiers_snapshot, published_by, published_at, created_at
                  FROM price_rule_version
                 WHERE rule_id = ? AND app_id = ? AND tenant_id = ?
                 ORDER BY version_no DESC, id DESC
                """, (rs, n) -> new RuleVersion(
                rs.getString("version_id"), rs.getString("app_id"), rs.getString("tenant_id"),
                rs.getString("rule_id"), rs.getString("rule_code"), rs.getLong("version_no"),
                rs.getString("rule_snapshot"), rs.getString("tiers_snapshot"),
                rs.getString("published_by"), JdbcTimes.toInstant(rs, "published_at"),
                JdbcTimes.toInstant(rs, "created_at")),
                ruleId, appId, tenantId);
    }

    private static Timestamp ts(Instant instant) {
        return JdbcTimes.toTimestamp(instant);
    }
}
