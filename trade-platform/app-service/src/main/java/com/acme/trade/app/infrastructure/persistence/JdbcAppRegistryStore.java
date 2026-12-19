package com.acme.trade.app.infrastructure.persistence;

import com.acme.trade.app.domain.model.AppTenantBinding;
import com.acme.trade.app.domain.model.RegisteredApp;
import com.acme.trade.app.domain.port.AppRegistryStore;
import com.acme.trade.shared.error.BusinessException;
import com.acme.trade.shared.error.TradeErrorCode;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.Optional;

/**
 * 接入应用与租户绑定的 JDBC 实现。
 */
@Repository
public class JdbcAppRegistryStore implements AppRegistryStore {

    private static final String APP_COLUMNS =
            "app_id, app_name, app_type, status, contact, created_at, updated_at";

    private final JdbcTemplate jdbc;

    public JdbcAppRegistryStore(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public void insertApp(RegisteredApp app) {
        try {
            jdbc.update("""
                    INSERT INTO app_registry (app_id, app_name, app_type, status, contact, created_at, updated_at)
                    VALUES (?, ?, ?, ?, ?, ?, ?)
                    """,
                    app.appId(), app.appName(), app.appType(), app.status(), app.contact(),
                    Timestamp.from(app.createdAt()), Timestamp.from(app.updatedAt()));
        } catch (DuplicateKeyException e) {
            throw new BusinessException(TradeErrorCode.APP_EXISTS, "应用已登记: " + app.appId());
        }
    }

    @Override
    public Optional<RegisteredApp> findApp(String appId) {
        return jdbc.query("SELECT " + APP_COLUMNS + " FROM app_registry WHERE app_id = ?",
                this::mapApp, appId).stream().findFirst();
    }

    @Override
    public List<RegisteredApp> listApps(String status) {
        if (status == null) {
            return jdbc.query("SELECT " + APP_COLUMNS + " FROM app_registry ORDER BY created_at DESC",
                    this::mapApp);
        }
        return jdbc.query("SELECT " + APP_COLUMNS + " FROM app_registry WHERE status = ?"
                + " ORDER BY created_at DESC", this::mapApp, status);
    }

    @Override
    public void updateAppStatus(String appId, String status, Instant updatedAt) {
        jdbc.update("UPDATE app_registry SET status = ?, updated_at = ? WHERE app_id = ?",
                status, Timestamp.from(updatedAt), appId);
    }

    @Override
    public void insertBinding(AppTenantBinding binding) {
        try {
            jdbc.update("""
                    INSERT INTO app_tenant_binding (app_id, tenant_id, status, created_at, updated_at)
                    VALUES (?, ?, ?, ?, ?)
                    """,
                    binding.appId(), binding.tenantId(), binding.status(),
                    Timestamp.from(binding.createdAt()), Timestamp.from(binding.updatedAt()));
        } catch (DuplicateKeyException e) {
            throw new BusinessException(TradeErrorCode.APP_EXISTS,
                    "应用与租户的绑定已存在: " + binding.appId() + "/" + binding.tenantId());
        }
    }

    @Override
    public Optional<AppTenantBinding> findBinding(String appId, String tenantId) {
        return jdbc.query("SELECT app_id, tenant_id, status, created_at, updated_at"
                        + " FROM app_tenant_binding WHERE app_id = ? AND tenant_id = ?",
                this::mapBinding, appId, tenantId).stream().findFirst();
    }

    @Override
    public List<AppTenantBinding> listBindings(String appId) {
        return jdbc.query("SELECT app_id, tenant_id, status, created_at, updated_at"
                + " FROM app_tenant_binding WHERE app_id = ? ORDER BY created_at", this::mapBinding, appId);
    }

    @Override
    public void updateBindingStatus(String appId, String tenantId, String status, Instant updatedAt) {
        jdbc.update("UPDATE app_tenant_binding SET status = ?, updated_at = ?"
                + " WHERE app_id = ? AND tenant_id = ?", status, Timestamp.from(updatedAt), appId, tenantId);
    }

    private RegisteredApp mapApp(ResultSet rs, int rowNum) throws SQLException {
        return new RegisteredApp(
                rs.getString("app_id"),
                rs.getString("app_name"),
                rs.getString("app_type"),
                rs.getString("status"),
                rs.getString("contact"),
                rs.getTimestamp("created_at").toInstant(),
                rs.getTimestamp("updated_at").toInstant());
    }

    private AppTenantBinding mapBinding(ResultSet rs, int rowNum) throws SQLException {
        return new AppTenantBinding(
                rs.getString("app_id"),
                rs.getString("tenant_id"),
                rs.getString("status"),
                rs.getTimestamp("created_at").toInstant(),
                rs.getTimestamp("updated_at").toInstant());
    }
}
