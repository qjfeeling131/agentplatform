package com.acme.trade.app.application;

import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.sql.Timestamp;
import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.Optional;

/**
 * 应用与租户绑定的登记、查询与访问判定。
 *
 * <p>访问判定采用最严格口径：应用与绑定必须同时为 ACTIVE；
 * 任一缺失或非 ACTIVE 都视为拒绝，避免向调用方泄露资源存在性差异。</p>
 */
@Service
public class AppRegistryService {

    public static final String STATUS_ACTIVE = "ACTIVE";

    private final JdbcTemplate jdbcTemplate;
    private final Clock clock = Clock.systemUTC();

    public AppRegistryService(JdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = jdbcTemplate;
    }

    public record ApplicationView(
            String appId, String appName, String appType, String status, String contact,
            Instant createdAt, Instant updatedAt) {
    }

    public record BindingView(
            String appId, String tenantId, String status, Instant createdAt, Instant updatedAt) {
    }

    public record AppRegistration(String appId, String appName, String appType, String contact) {
    }

    @Transactional
    public ApplicationView register(AppRegistration registration) {
        requireText(registration.appId(), "appId");
        requireText(registration.appName(), "appName");
        requireText(registration.appType(), "appType");
        if (findApplication(registration.appId()).isPresent()) {
            throw new AppRegistryException("APP_EXISTS", 409,
                    "应用已登记: " + registration.appId());
        }
        Instant now = clock.instant();
        try {
            jdbcTemplate.update("""
                    INSERT INTO app_registry (app_id, app_name, app_type, status, contact,
                        created_at, updated_at)
                    VALUES (?, ?, ?, ?, ?, ?, ?)
                    """,
                    registration.appId().trim(), registration.appName().trim(),
                    registration.appType().trim(), STATUS_ACTIVE, blankToNull(registration.contact()),
                    Timestamp.from(now), Timestamp.from(now));
        } catch (DuplicateKeyException e) {
            // 并发登记：与先到请求冲突，按已存在处理。
            throw new AppRegistryException("APP_EXISTS", 409, "应用已登记: " + registration.appId());
        }
        return findApplication(registration.appId()).orElseThrow();
    }

    @Transactional(readOnly = true)
    public ApplicationView getApplication(String appId) {
        return findApplication(appId)
                .orElseThrow(() -> new AppRegistryException("APP_NOT_FOUND", 404,
                        "应用不存在: " + appId));
    }

    @Transactional(readOnly = true)
    public List<BindingView> listBindings(String appId) {
        if (findApplication(appId).isEmpty()) {
            throw new AppRegistryException("APP_NOT_FOUND", 404, "应用不存在: " + appId);
        }
        return jdbcTemplate.query("""
                SELECT app_id, tenant_id, status, created_at, updated_at
                  FROM app_tenant_binding
                 WHERE app_id = ?
                 ORDER BY tenant_id
                """,
                (rs, n) -> new BindingView(
                        rs.getString("app_id"), rs.getString("tenant_id"), rs.getString("status"),
                        rs.getTimestamp("created_at").toInstant(),
                        rs.getTimestamp("updated_at").toInstant()),
                appId);
    }

    /**
     * 绑定租户：幂等。已存在则置为 ACTIVE 并刷新时间，不存在则新建。
     */
    @Transactional
    public BindingView bindTenant(String appId, String tenantId) {
        requireText(tenantId, "tenantId");
        if (findApplication(appId).isEmpty()) {
            throw new AppRegistryException("APP_NOT_FOUND", 404, "应用不存在: " + appId);
        }
        Instant now = clock.instant();
        int updated = jdbcTemplate.update("""
                UPDATE app_tenant_binding
                   SET status = ?, updated_at = ?
                 WHERE app_id = ? AND tenant_id = ?
                """,
                STATUS_ACTIVE, Timestamp.from(now), appId, tenantId.trim());
        if (updated == 0) {
            try {
                jdbcTemplate.update("""
                        INSERT INTO app_tenant_binding (app_id, tenant_id, status, created_at, updated_at)
                        VALUES (?, ?, ?, ?, ?)
                        """,
                        appId, tenantId.trim(), STATUS_ACTIVE, Timestamp.from(now), Timestamp.from(now));
            } catch (DuplicateKeyException e) {
                jdbcTemplate.update("""
                        UPDATE app_tenant_binding
                           SET status = ?, updated_at = ?
                         WHERE app_id = ? AND tenant_id = ?
                        """,
                        STATUS_ACTIVE, Timestamp.from(now), appId, tenantId.trim());
            }
        }
        return findBinding(appId, tenantId.trim()).orElseThrow();
    }

    /**
     * 解绑：幂等。已不存在或已撤销都返回成功语义（由 Controller 转 204）。
     */
    @Transactional
    public void unbindTenant(String appId, String tenantId) {
        if (findApplication(appId).isEmpty()) {
            throw new AppRegistryException("APP_NOT_FOUND", 404, "应用不存在: " + appId);
        }
        jdbcTemplate.update("""
                UPDATE app_tenant_binding
                   SET status = 'REVOKED', updated_at = ?
                 WHERE app_id = ? AND tenant_id = ? AND status <> 'REVOKED'
                """,
                Timestamp.from(clock.instant()), appId, tenantId);
    }

    /**
     * 访问判定：应用与绑定同时 ACTIVE 才允许；否则一律拒绝。
     */
    @Transactional(readOnly = true)
    public boolean checkAccess(String appId, String tenantId) {
        if (appId == null || appId.isBlank() || tenantId == null || tenantId.isBlank()) {
            return false;
        }
        Integer count = jdbcTemplate.queryForObject("""
                SELECT COUNT(*)
                  FROM app_registry a
                  JOIN app_tenant_binding b ON b.app_id = a.app_id
                 WHERE a.app_id = ? AND a.status = 'ACTIVE'
                   AND b.tenant_id = ? AND b.status = 'ACTIVE'
                """, Integer.class, appId, tenantId);
        return count != null && count > 0;
    }

    private Optional<ApplicationView> findApplication(String appId) {
        if (appId == null || appId.isBlank()) {
            return Optional.empty();
        }
        return jdbcTemplate.query("""
                SELECT app_id, app_name, app_type, status, contact, created_at, updated_at
                  FROM app_registry
                 WHERE app_id = ?
                """,
                (rs, n) -> new ApplicationView(
                        rs.getString("app_id"), rs.getString("app_name"), rs.getString("app_type"),
                        rs.getString("status"), rs.getString("contact"),
                        rs.getTimestamp("created_at").toInstant(),
                        rs.getTimestamp("updated_at").toInstant()),
                appId).stream().findFirst();
    }

    private Optional<BindingView> findBinding(String appId, String tenantId) {
        return jdbcTemplate.query("""
                SELECT app_id, tenant_id, status, created_at, updated_at
                  FROM app_tenant_binding
                 WHERE app_id = ? AND tenant_id = ?
                """,
                (rs, n) -> new BindingView(
                        rs.getString("app_id"), rs.getString("tenant_id"), rs.getString("status"),
                        rs.getTimestamp("created_at").toInstant(),
                        rs.getTimestamp("updated_at").toInstant()),
                appId, tenantId).stream().findFirst();
    }

    private static void requireText(String value, String field) {
        if (value == null || value.isBlank()) {
            throw new AppRegistryException("VALIDATION_ERROR", 400, field + " 不能为空");
        }
    }

    private static String blankToNull(String value) {
        return value == null || value.isBlank() ? null : value.trim();
    }
}
