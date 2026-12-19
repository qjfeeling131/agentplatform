package com.acme.trade.app.application;

import com.acme.trade.app.application.command.AppCommands.BindTenant;
import com.acme.trade.app.application.command.AppCommands.ChangeStatus;
import com.acme.trade.app.application.command.AppCommands.RegisterApp;
import com.acme.trade.app.domain.model.AppTenantBinding;
import com.acme.trade.app.domain.model.RegisteredApp;
import com.acme.trade.app.domain.port.AppRegistryStore;
import com.acme.trade.shared.error.BusinessException;
import com.acme.trade.shared.error.TradeErrorCode;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.regex.Pattern;

/**
 * 接入应用登记用例：注册、启停、租户绑定。
 *
 * <p>appId 由接入方提供并作为全局唯一标识；租户绑定是交易接口上下文可信性的登记依据，
 * 绑定失效后该应用不能再代表该租户发起交易。</p>
 */
@Service
public class AppRegistryService {

    private static final Pattern ID_PATTERN = Pattern.compile("^[A-Za-z0-9][A-Za-z0-9_-]{3,63}$");
    private static final String STATUS_ACTIVE = "ACTIVE";
    private static final String STATUS_DISABLED = "DISABLED";
    private static final String BINDING_INACTIVE = "INACTIVE";

    private final AppRegistryStore store;
    private final Clock clock;

    public AppRegistryService(AppRegistryStore store, Clock clock) {
        this.store = store;
        this.clock = clock;
    }

    @Transactional
    public RegisteredApp register(RegisterApp command) {
        if (command == null) {
            throw new BusinessException(TradeErrorCode.VALIDATION_ERROR, "请求体不能为空");
        }
        String appId = requireId(command.appId(), "appId");
        if (command.appName() == null || command.appName().isBlank()) {
            throw new BusinessException(TradeErrorCode.VALIDATION_ERROR, "appName 不能为空");
        }
        if (store.findApp(appId).isPresent()) {
            throw new BusinessException(TradeErrorCode.APP_EXISTS, "应用已登记: " + appId);
        }
        Instant now = clock.instant();
        RegisteredApp app = new RegisteredApp(
                appId,
                command.appName().trim(),
                command.appType() == null || command.appType().isBlank()
                        ? "BUSINESS" : command.appType().trim().toUpperCase(),
                STATUS_ACTIVE,
                command.contact() == null ? null : command.contact().trim(),
                now, now);
        store.insertApp(app);
        return app;
    }

    @Transactional(readOnly = true)
    public RegisteredApp get(String appId) {
        return store.findApp(appId)
                .orElseThrow(() -> new BusinessException(TradeErrorCode.APP_NOT_FOUND, "应用不存在: " + appId));
    }

    @Transactional(readOnly = true)
    public List<RegisteredApp> list(String status) {
        return store.listApps(status == null || status.isBlank() ? null : status.trim().toUpperCase());
    }

    @Transactional
    public RegisteredApp changeStatus(String appId, ChangeStatus command) {
        RegisteredApp existing = get(appId);
        String status = command == null || command.status() == null ? null : command.status().trim().toUpperCase();
        if (!STATUS_ACTIVE.equals(status) && !STATUS_DISABLED.equals(status)) {
            throw new BusinessException(TradeErrorCode.VALIDATION_ERROR, "status 只能是 ACTIVE 或 DISABLED");
        }
        if (status.equals(existing.status())) {
            return existing;
        }
        store.updateAppStatus(appId, status, clock.instant());
        return get(appId);
    }

    @Transactional
    public AppTenantBinding bindTenant(String appId, BindTenant command) {
        get(appId);
        String tenantId = requireId(command == null ? null : command.tenantId(), "tenantId");
        Instant now = clock.instant();
        AppTenantBinding existing = store.findBinding(appId, tenantId).orElse(null);
        if (existing != null) {
            if (STATUS_ACTIVE.equals(existing.status())) {
                return existing;
            }
            store.updateBindingStatus(appId, tenantId, STATUS_ACTIVE, now);
            return store.findBinding(appId, tenantId).orElseThrow();
        }
        AppTenantBinding binding = new AppTenantBinding(appId, tenantId, STATUS_ACTIVE, now, now);
        store.insertBinding(binding);
        return binding;
    }

    @Transactional
    public AppTenantBinding unbindTenant(String appId, String tenantId) {
        get(appId);
        AppTenantBinding existing = store.findBinding(appId, tenantId)
                .orElseThrow(() -> new BusinessException(TradeErrorCode.APP_BINDING_NOT_FOUND,
                        "应用未绑定该租户: " + tenantId));
        if (BINDING_INACTIVE.equals(existing.status())) {
            return existing;
        }
        store.updateBindingStatus(appId, tenantId, BINDING_INACTIVE, clock.instant());
        return store.findBinding(appId, tenantId).orElseThrow();
    }

    @Transactional(readOnly = true)
    public List<AppTenantBinding> listBindings(String appId) {
        get(appId);
        return store.listBindings(appId);
    }

    private static String requireId(String value, String field) {
        if (value == null || value.isBlank() || !ID_PATTERN.matcher(value.trim()).matches()) {
            throw new BusinessException(TradeErrorCode.VALIDATION_ERROR,
                    field + " 需为 4-64 位字母、数字、下划线或短横线");
        }
        return value.trim();
    }
}
