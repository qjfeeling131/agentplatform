package com.acme.trade.product.infrastructure.persistence;

import com.acme.trade.product.domain.model.ProductModels.AuditLog;
import com.acme.trade.product.domain.model.ProductModels.ChannelProduct;
import com.acme.trade.product.domain.model.ProductModels.ChannelPublishState;
import com.acme.trade.product.domain.model.ProductModels.Grant;
import com.acme.trade.product.domain.model.ProductModels.PublishRecord;
import com.acme.trade.product.domain.port.ProductStores.GrantStore;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * 渠道授权、渠道商品目录、生命周期记录与审计日志的 JDBC 适配器。
 */
@Repository
public class JdbcGrantStore implements GrantStore {

    private final JdbcTemplate jdbc;

    public JdbcGrantStore(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    // ============================ 授权 ============================

    private static final String GRANT_COLUMNS = """
            grant_id, app_id, tenant_id, product_id, target_tenant_id, target_app_id, channel_code,
            permission_type, status, valid_from, valid_to, created_by, created_at, updated_at, version
            """;

    @Override
    public Grant insertGrant(Grant g) {
        jdbc.update("""
                INSERT INTO product_channel_grant (grant_id, app_id, tenant_id, product_id,
                    target_tenant_id, target_app_id, channel_code, permission_type, status,
                    valid_from, valid_to, created_by, created_at, updated_at, version)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                """,
                g.grantId(), g.appId(), g.tenantId(), g.productId(), g.targetTenantId(),
                g.targetAppId(), g.channelCode(), g.permissionType(), g.status(),
                ts(g.validFrom()), ts(g.validTo()), g.createdBy(),
                ts(g.createdAt()), ts(g.updatedAt()), g.version());
        return g;
    }

    @Override
    public Optional<Grant> findGrant(String grantId, String appId, String tenantId) {
        return jdbc.query("SELECT " + GRANT_COLUMNS + " FROM product_channel_grant "
                        + "WHERE grant_id = ? AND app_id = ? AND tenant_id = ?",
                (rs, n) -> mapGrant(rs), grantId, appId, tenantId).stream().findFirst();
    }

    @Override
    public List<Grant> listGrants(String appId, String tenantId, String channelCode,
                                  String targetAppId, String productId, String status) {
        StringBuilder sql = new StringBuilder("SELECT " + GRANT_COLUMNS
                + " FROM product_channel_grant WHERE app_id = ? AND tenant_id = ?");
        List<Object> args = new ArrayList<>();
        args.add(appId);
        args.add(tenantId);
        if (channelCode != null && !channelCode.isBlank()) {
            sql.append(" AND channel_code = ?");
            args.add(channelCode);
        }
        if (targetAppId != null && !targetAppId.isBlank()) {
            sql.append(" AND target_app_id = ?");
            args.add(targetAppId);
        }
        if (productId != null && !productId.isBlank()) {
            sql.append(" AND product_id = ?");
            args.add(productId);
        }
        if (status != null && !status.isBlank()) {
            sql.append(" AND status = ?");
            args.add(status);
        }
        sql.append(" ORDER BY id DESC");
        return jdbc.query(sql.toString(), (rs, n) -> mapGrant(rs), args.toArray());
    }

    @Override
    public void updateGrantStatus(String grantId, String appId, String tenantId, String status) {
        jdbc.update("""
                UPDATE product_channel_grant
                   SET status = ?, updated_at = ?, version = version + 1
                 WHERE grant_id = ? AND app_id = ? AND tenant_id = ?
                """,
                status, ts(Instant.now()), grantId, appId, tenantId);
    }

    private Grant mapGrant(java.sql.ResultSet rs) throws java.sql.SQLException {
        return new Grant(
                rs.getString("grant_id"), rs.getString("app_id"), rs.getString("tenant_id"),
                rs.getString("product_id"), rs.getString("target_tenant_id"),
                rs.getString("target_app_id"), rs.getString("channel_code"),
                rs.getString("permission_type"), rs.getString("status"),
                JdbcTimes.toInstant(rs, "valid_from"), JdbcTimes.toInstant(rs, "valid_to"),
                rs.getString("created_by"), JdbcTimes.toInstant(rs, "created_at"),
                JdbcTimes.toInstant(rs, "updated_at"), rs.getLong("version"));
    }

    // ============================ 渠道商品 ============================

    @Override
    public List<ChannelProduct> listChannelProducts(String appId, String tenantId,
                                                    String channelCode, String targetAppId, Instant now) {
        // 1) 当前租户自有已发布商品；有渠道状态记录时必须该渠道为 PUBLISHED，
        //    没有渠道状态记录的历史商品保持“已发布即可售”。
        Map<String, ChannelProduct> merged = new LinkedHashMap<>();
        jdbc.query("""
                SELECT p.product_id, p.product_no, p.name, p.category_id, p.status
                  FROM product p
                 WHERE p.app_id = ? AND p.tenant_id = ? AND p.status = 'PUBLISHED'
                   AND (NOT EXISTS (SELECT 1 FROM product_channel_publish_state s
                                     WHERE s.app_id = p.app_id AND s.tenant_id = p.tenant_id
                                       AND s.product_id = p.product_id)
                        OR EXISTS (SELECT 1 FROM product_channel_publish_state s
                                    WHERE s.app_id = p.app_id AND s.tenant_id = p.tenant_id
                                      AND s.product_id = p.product_id
                                      AND s.channel_code = ? AND s.status = 'PUBLISHED'))
                 ORDER BY p.id DESC
                """, rs -> {
            String productId = rs.getString("product_id");
            merged.put(productId, new ChannelProduct(
                    productId, rs.getString("product_no"), rs.getString("name"),
                    rs.getString("category_id"), rs.getString("status"), channelCode, false));
        }, appId, tenantId, channelCode);

        // 2) 经有效授权可见的商品；授权必须显式指向调用方租户与应用，禁止跨租户读取。
        String sql = """
                SELECT DISTINCT p.product_id, p.product_no, p.name, p.category_id, p.status
                  FROM product_channel_grant g
                  JOIN product p ON p.product_id = g.product_id
                 WHERE g.status = 'ACTIVE' AND p.status = 'PUBLISHED'
                   AND g.target_tenant_id = ? AND g.target_app_id = ?
                   AND (g.channel_code = ? OR g.channel_code IS NULL)
                   AND (g.valid_from IS NULL OR g.valid_from <= ?)
                   AND (g.valid_to IS NULL OR g.valid_to > ?)
                   AND (NOT EXISTS (SELECT 1 FROM product_channel_publish_state s
                                     WHERE s.app_id = p.app_id AND s.tenant_id = p.tenant_id
                                       AND s.product_id = p.product_id)
                        OR EXISTS (SELECT 1 FROM product_channel_publish_state s
                                    WHERE s.app_id = p.app_id AND s.tenant_id = p.tenant_id
                                      AND s.product_id = p.product_id
                                      AND s.channel_code = ? AND s.status = 'PUBLISHED'))
                """;
        Timestamp t = ts(now);
        jdbc.query(sql, rs -> {
            String productId = rs.getString("product_id");
            merged.put(productId, new ChannelProduct(
                    productId, rs.getString("product_no"), rs.getString("name"),
                    rs.getString("category_id"), rs.getString("status"), channelCode, true));
        }, tenantId, targetAppId, channelCode, t, t, channelCode);

        return List.copyOf(merged.values());
    }

    // ============================ 渠道有效发布状态 ============================

    @Override
    public List<ChannelPublishState> listChannelPublishStates(String productId, String appId,
                                                              String tenantId) {
        return jdbc.query("""
                SELECT app_id, tenant_id, product_id, channel_code, status, product_version,
                       published_at, updated_at
                  FROM product_channel_publish_state
                 WHERE app_id = ? AND tenant_id = ? AND product_id = ?
                 ORDER BY channel_code
                """,
                (rs, n) -> new ChannelPublishState(
                        rs.getString("app_id"), rs.getString("tenant_id"),
                        rs.getString("product_id"), rs.getString("channel_code"),
                        rs.getString("status"), rs.getLong("product_version"),
                        JdbcTimes.toInstant(rs, "published_at"), JdbcTimes.toInstant(rs, "updated_at")),
                appId, tenantId, productId);
    }

    @Override
    public void upsertChannelPublishState(ChannelPublishState state) {
        int updated = jdbc.update("""
                UPDATE product_channel_publish_state
                   SET status = ?, product_version = ?, published_at = COALESCE(?, published_at),
                       updated_at = ?
                 WHERE app_id = ? AND tenant_id = ? AND product_id = ? AND channel_code = ?
                """,
                state.status(), state.productVersion(), ts(state.publishedAt()), ts(state.updatedAt()),
                state.appId(), state.tenantId(), state.productId(), state.channelCode());
        if (updated > 0) {
            return;
        }
        try {
            jdbc.update("""
                    INSERT INTO product_channel_publish_state (app_id, tenant_id, product_id,
                        channel_code, status, product_version, published_at, updated_at)
                    VALUES (?, ?, ?, ?, ?, ?, ?, ?)
                    """,
                    state.appId(), state.tenantId(), state.productId(), state.channelCode(),
                    state.status(), state.productVersion(), ts(state.publishedAt()), ts(state.updatedAt()));
        } catch (org.springframework.dao.DuplicateKeyException e) {
            // 并发首次发布：另一请求已插入同一渠道状态，转为更新。
            jdbc.update("""
                    UPDATE product_channel_publish_state
                       SET status = ?, product_version = ?, published_at = COALESCE(?, published_at),
                           updated_at = ?
                     WHERE app_id = ? AND tenant_id = ? AND product_id = ? AND channel_code = ?
                    """,
                    state.status(), state.productVersion(), ts(state.publishedAt()), ts(state.updatedAt()),
                    state.appId(), state.tenantId(), state.productId(), state.channelCode());
        }
    }

    @Override
    public void markAllChannelsOffShelf(String productId, String appId, String tenantId,
                                        long productVersion, Instant updatedAt) {
        jdbc.update("""
                UPDATE product_channel_publish_state
                   SET status = 'OFF_SHELF', product_version = ?, updated_at = ?
                 WHERE app_id = ? AND tenant_id = ? AND product_id = ? AND status <> 'OFF_SHELF'
                """,
                productVersion, ts(updatedAt), appId, tenantId, productId);
    }

    // ============================ 生命周期记录 / 审计 ============================

    @Override
    public void insertPublishRecord(PublishRecord r) {
        jdbc.update("""
                INSERT INTO product_publish_record (record_id, app_id, tenant_id, product_id, action,
                    from_status, to_status, channel_code, product_version, operator_id, comment, created_at)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                """,
                r.recordId(), r.appId(), r.tenantId(), r.productId(), r.action(),
                r.fromStatus(), r.toStatus(), r.channelCode(), r.productVersion(),
                r.operatorId(), r.comment(), ts(r.createdAt()));
    }

    @Override
    public void insertAuditLog(AuditLog a) {
        jdbc.update("""
                INSERT INTO product_audit_log (audit_id, app_id, tenant_id, aggregate_type, aggregate_id,
                    action, operator_id, before_data, after_data, trace_id, created_at)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                """,
                a.auditId(), a.appId(), a.tenantId(), a.aggregateType(), a.aggregateId(),
                a.action(), a.operatorId(), a.beforeData(), a.afterData(), a.traceId(), ts(a.createdAt()));
    }

    private static Timestamp ts(Instant instant) {
        return JdbcTimes.toTimestamp(instant);
    }
}
