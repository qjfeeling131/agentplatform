package com.acme.trade.app.domain.port;

import com.acme.trade.app.domain.model.AppTenantBinding;
import com.acme.trade.app.domain.model.RegisteredApp;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

/**
 * 接入应用与租户绑定的存储端口。
 */
public interface AppRegistryStore {

    void insertApp(RegisteredApp app);

    Optional<RegisteredApp> findApp(String appId);

    List<RegisteredApp> listApps(String status);

    void updateAppStatus(String appId, String status, Instant updatedAt);

    void insertBinding(AppTenantBinding binding);

    Optional<AppTenantBinding> findBinding(String appId, String tenantId);

    List<AppTenantBinding> listBindings(String appId);

    void updateBindingStatus(String appId, String tenantId, String status, Instant updatedAt);
}
