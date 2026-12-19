package com.acme.trade.product.infrastructure.persistence;

import com.acme.trade.product.domain.model.ProductModels.PriceQuote;
import com.acme.trade.product.domain.model.ProductModels.QuoteLine;
import com.acme.trade.product.domain.port.ProductStores.QuoteStore;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

import java.sql.Timestamp;
import java.util.List;
import java.util.Optional;

/**
 * 报价单与明细的 JDBC 适配器。
 */
@Repository
public class JdbcQuoteStore implements QuoteStore {

    private final JdbcTemplate jdbc;

    public JdbcQuoteStore(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    @Transactional
    public PriceQuote insertQuote(PriceQuote q) {
        jdbc.update("""
                INSERT INTO price_quote (quote_id, app_id, tenant_id, channel_code, price_list_code,
                    user_segment, currency, total_amount, discount_amount, payable_amount,
                    applied_rules_json, expires_at, created_at, version)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                """,
                q.quoteId(), q.appId(), q.tenantId(), q.channelCode(), q.priceListCode(),
                q.userSegment(), q.currency(), q.totalAmount(), q.discountAmount(), q.payableAmount(),
                JdbcJson.write(q.appliedRules()), ts(q.expiresAt()), ts(q.createdAt()), q.version());

        for (QuoteLine item : q.items()) {
            jdbc.update("""
                    INSERT INTO price_quote_item (app_id, tenant_id, quote_id, sku_id, product_id,
                        quantity, base_unit_price, final_unit_price, unit_price, total_amount,
                        discount_amount, rule_id, rule_code, tier_min_qty, tier_max_qty,
                        detail_json, created_at)
                    VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                    """,
                    q.appId(), q.tenantId(), q.quoteId(), item.skuId(), item.productId(),
                    item.quantity(), item.baseUnitPrice(), item.finalUnitPrice(), item.unitPrice(),
                    item.totalAmount(), item.discountAmount(), item.ruleId(), item.ruleCode(),
                    item.tierMinQty(), item.tierMaxQty(), JdbcJson.write(item.detail()),
                    ts(item.createdAt()));
        }
        return q;
    }

    @Override
    public Optional<PriceQuote> findQuote(String quoteId, String appId, String tenantId) {
        List<PriceQuote> quotes = jdbc.query("""
                SELECT quote_id, app_id, tenant_id, channel_code, price_list_code, user_segment,
                       currency, total_amount, discount_amount, payable_amount, applied_rules_json,
                       expires_at, created_at, version
                  FROM price_quote
                 WHERE quote_id = ? AND app_id = ? AND tenant_id = ?
                """, (rs, n) -> new PriceQuote(
                rs.getString("quote_id"), rs.getString("app_id"), rs.getString("tenant_id"),
                rs.getString("channel_code"), rs.getString("price_list_code"), rs.getString("user_segment"),
                rs.getString("currency"), rs.getLong("total_amount"), rs.getLong("discount_amount"),
                rs.getLong("payable_amount"), JdbcJson.readMapList(rs.getString("applied_rules_json")),
                JdbcTimes.toInstant(rs, "expires_at"), JdbcTimes.toInstant(rs, "created_at"),
                rs.getLong("version"), List.of()),
                quoteId, appId, tenantId);
        if (quotes.isEmpty()) {
            return Optional.empty();
        }
        PriceQuote header = quotes.get(0);
        List<QuoteLine> items = jdbc.query("""
                SELECT quote_id, sku_id, product_id, quantity, base_unit_price, final_unit_price,
                       unit_price, total_amount, discount_amount, rule_id, rule_code, tier_min_qty,
                       tier_max_qty, detail_json, created_at
                  FROM price_quote_item
                 WHERE quote_id = ? AND app_id = ? AND tenant_id = ?
                 ORDER BY id
                """, (rs, n) -> new QuoteLine(
                rs.getString("quote_id"), rs.getString("sku_id"), rs.getString("product_id"),
                rs.getInt("quantity"), rs.getLong("base_unit_price"), rs.getLong("final_unit_price"),
                rs.getLong("unit_price"), rs.getLong("total_amount"), rs.getLong("discount_amount"),
                rs.getString("rule_id"), rs.getString("rule_code"),
                rs.getObject("tier_min_qty", Long.class), rs.getObject("tier_max_qty", Long.class),
                JdbcJson.readMap(rs.getString("detail_json")),
                JdbcTimes.toInstant(rs, "created_at")),
                quoteId, appId, tenantId);
        return Optional.of(new PriceQuote(header.quoteId(), header.appId(), header.tenantId(),
                header.channelCode(), header.priceListCode(), header.userSegment(), header.currency(),
                header.totalAmount(), header.discountAmount(), header.payableAmount(),
                header.appliedRules(), header.expiresAt(), header.createdAt(), header.version(), items));
    }

    private static Timestamp ts(java.time.Instant instant) {
        return JdbcTimes.toTimestamp(instant);
    }
}
