package com.acme.trade.app.application;

import com.acme.trade.shared.error.BusinessException;
import com.acme.trade.shared.error.TradeErrorCode;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.Optional;

@Service
public class AppRegistryService {

    private static final String ACTIVE = "ACTIVE";

    private final JdbcTemplate jdbcTemplate;
    private final RowMapper<AppView> appRowMapper = (rs, rowNum) -> new AppView(
            rs.getString("app_id"),
            rs.getString("app_name"),
            rs.getString("app_type"),
            rs.getString("status"),
            rs.getString("contact"),
            rs.getTimestamp("created_at").toInstant(),
            rs.getTimestamp("updated_at").toInstant());
    private final RowMapper<BindingView> bindingRowMapper = (rs, rowNum) -> new BindingView(
            rs.getString("app_id"),
            rs.getString("tenant_id"),
            rs.getString("status"),
            rs.getTimestamp("created_at").toInstant(),
            rs.getTimestamp("updated_at").toInstant());

    public AppRegistryService(JdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = jdbcTemplate;
    }

    public AppView register(String appId, String appName, String appType, String status, String contact) {
        Instant now = Instant.now();
        try {
            jdbcTemplate.update("""
                            INSERT INTO app_registry
                                (app_id, app_name, app_type, status, contact, created_at, updated_at)
                            VALUES (?, ?, ?, ?, ?, ?, ?)
                            """,
                    appId, appName, appType, status, contact, Timestamp.from(now), Timestamp.from(now));
        } catch (DuplicateKeyException e) {
            throw new BusinessException(TradeErrorCode.APP_EXISTS);
        }
        return get(appId);
    }

    public AppView get(String appId) {
        return findApp(appId).orElseThrow(() -> new BusinessException(TradeErrorCode.APP_NOT_FOUND));
    }

    @Transactional
    public BindingView bind(String appId, String tenantId) {
        getForUpdate(appId);
        Instant now = Instant.now();
        int updated = jdbcTemplate.update("""
                        UPDATE app_tenant_binding SET status = ?, updated_at = ?
                        WHERE app_id = ? AND tenant_id = ?
                        """,
                ACTIVE, Timestamp.from(now), appId, tenantId);
        if (updated == 0) {
            jdbcTemplate.update("""
                            INSERT INTO app_tenant_binding (app_id, tenant_id, status, created_at, updated_at)
                            VALUES (?, ?, ?, ?, ?)
                            """,
                    appId, tenantId, ACTIVE, Timestamp.from(now), Timestamp.from(now));
        }
        return findBinding(appId, tenantId).orElseThrow();
    }

    @Transactional
    public void unbind(String appId, String tenantId) {
        get(appId);
        jdbcTemplate.update("""
                        UPDATE app_tenant_binding
                        SET status = 'UNBOUND', updated_at = ?
                        WHERE app_id = ? AND tenant_id = ?
                        """,
                Timestamp.from(Instant.now()), appId, tenantId);
    }

    public List<BindingView> bindings(String appId) {
        get(appId);
        return jdbcTemplate.query("""
                        SELECT app_id, tenant_id, status, created_at, updated_at
                        FROM app_tenant_binding
                        WHERE app_id = ?
                        ORDER BY tenant_id
                        """,
                bindingRowMapper, appId);
    }

    public AccessView checkAccess(String appId, String tenantId) {
        AppView app = get(appId);
        if (!ACTIVE.equals(app.status())) {
            throw new BusinessException(TradeErrorCode.APP_ACCESS_DENIED, "应用未处于 ACTIVE 状态");
        }
        BindingView binding = findBinding(appId, tenantId)
                .orElseThrow(() -> new BusinessException(TradeErrorCode.APP_BINDING_NOT_FOUND));
        if (!ACTIVE.equals(binding.status())) {
            throw new BusinessException(TradeErrorCode.APP_ACCESS_DENIED, "租户绑定未处于 ACTIVE 状态");
        }
        return new AccessView(appId, tenantId, ACTIVE);
    }

    private Optional<AppView> findApp(String appId) {
        return jdbcTemplate.query("""
                        SELECT app_id, app_name, app_type, status, contact, created_at, updated_at
                        FROM app_registry WHERE app_id = ?
                        """,
                appRowMapper, appId).stream().findFirst();
    }

    private AppView getForUpdate(String appId) {
        return jdbcTemplate.query("""
                        SELECT app_id, app_name, app_type, status, contact, created_at, updated_at
                        FROM app_registry WHERE app_id = ? FOR UPDATE
                        """,
                appRowMapper, appId).stream().findFirst()
                .orElseThrow(() -> new BusinessException(TradeErrorCode.APP_NOT_FOUND));
    }

    private Optional<BindingView> findBinding(String appId, String tenantId) {
        return jdbcTemplate.query("""
                        SELECT app_id, tenant_id, status, created_at, updated_at
                        FROM app_tenant_binding WHERE app_id = ? AND tenant_id = ?
                        """,
                bindingRowMapper, appId, tenantId).stream().findFirst();
    }

    public record AppView(
            String appId,
            String appName,
            String appType,
            String status,
            String contact,
            Instant createdAt,
            Instant updatedAt) {
    }

    public record BindingView(
            String appId,
            String tenantId,
            String status,
            Instant createdAt,
            Instant updatedAt) {
    }

    public record AccessView(String appId, String tenantId, String status) {
    }
}
