package com.acme.trade.app.interfaces.rest;

import com.acme.trade.app.application.AppRegistryService;
import com.acme.trade.app.application.command.AppCommands.BindTenant;
import com.acme.trade.app.application.command.AppCommands.ChangeStatus;
import com.acme.trade.app.application.command.AppCommands.RegisterApp;
import com.acme.trade.app.domain.model.AppTenantBinding;
import com.acme.trade.app.domain.model.RegisteredApp;
import com.acme.trade.shared.error.BusinessException;
import com.acme.trade.shared.error.TradeErrorCode;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.List;

/**
 * 接入应用管理接口（内部接口，使用共享密钥鉴权）。
 *
 * <p>这些接口不依赖应用上下文，因此放在 /internal 前缀下，仅允许内部运维/接入系统调用。</p>
 */
@RestController
@RequestMapping("/internal/v1/apps")
public class AppRegistryController {

    private final AppRegistryService appRegistryService;
    private final String internalSecret;

    public AppRegistryController(AppRegistryService appRegistryService,
                                 @Value("${trade.internal-secret:dev-internal-secret-change-me}")
                                 String internalSecret) {
        this.appRegistryService = appRegistryService;
        this.internalSecret = internalSecret;
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public RegisteredApp register(@RequestHeader(name = "X-Internal-Secret", required = false) String secret,
                                  @RequestBody RegisterApp command) {
        requireInternal(secret);
        return appRegistryService.register(command);
    }

    @GetMapping
    public List<RegisteredApp> list(@RequestHeader(name = "X-Internal-Secret", required = false) String secret,
                                    @RequestParam(name = "status", required = false) String status) {
        requireInternal(secret);
        return appRegistryService.list(status);
    }

    @GetMapping("/{appId}")
    public RegisteredApp get(@RequestHeader(name = "X-Internal-Secret", required = false) String secret,
                             @PathVariable String appId) {
        requireInternal(secret);
        return appRegistryService.get(appId);
    }

    @PostMapping("/{appId}/status")
    public RegisteredApp changeStatus(
            @RequestHeader(name = "X-Internal-Secret", required = false) String secret,
            @PathVariable String appId,
            @RequestBody ChangeStatus command) {
        requireInternal(secret);
        return appRegistryService.changeStatus(appId, command);
    }

    @PostMapping("/{appId}/tenants")
    public AppTenantBinding bindTenant(
            @RequestHeader(name = "X-Internal-Secret", required = false) String secret,
            @PathVariable String appId,
            @RequestBody BindTenant command) {
        requireInternal(secret);
        return appRegistryService.bindTenant(appId, command);
    }

    @GetMapping("/{appId}/tenants")
    public List<AppTenantBinding> listBindings(
            @RequestHeader(name = "X-Internal-Secret", required = false) String secret,
            @PathVariable String appId) {
        requireInternal(secret);
        return appRegistryService.listBindings(appId);
    }

    @PostMapping("/{appId}/tenants/{tenantId}/unbind")
    public AppTenantBinding unbindTenant(
            @RequestHeader(name = "X-Internal-Secret", required = false) String secret,
            @PathVariable String appId,
            @PathVariable String tenantId) {
        requireInternal(secret);
        return appRegistryService.unbindTenant(appId, tenantId);
    }

    private void requireInternal(String secret) {
        byte[] provided = secret == null ? new byte[0] : secret.getBytes(StandardCharsets.UTF_8);
        byte[] expected = internalSecret == null ? new byte[0] : internalSecret.getBytes(StandardCharsets.UTF_8);
        if (!MessageDigest.isEqual(provided, expected)) {
            throw new BusinessException(TradeErrorCode.FORBIDDEN, "内部接口鉴权失败");
        }
    }
}
