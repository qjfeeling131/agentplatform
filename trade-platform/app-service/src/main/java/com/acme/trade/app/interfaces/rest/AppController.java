package com.acme.trade.app.interfaces.rest;

import com.acme.trade.app.application.AppRegistryException;
import com.acme.trade.app.application.AppRegistryService;
import com.acme.trade.app.application.AppRegistryService.AppRegistration;
import com.acme.trade.app.application.AppRegistryService.ApplicationView;
import com.acme.trade.app.application.AppRegistryService.BindingView;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/**
 * 内部应用登记接口，仅允许携带 X-Internal-Secret 的服务间调用。
 */
@RestController
@RequestMapping("/internal/v1/apps")
public class AppController {

    private final AppRegistryService appRegistryService;

    public AppController(AppRegistryService appRegistryService) {
        this.appRegistryService = appRegistryService;
    }

    public record TenantBindingRequest(String tenantId) {
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public ApplicationView register(@RequestBody AppRegistration registration) {
        return appRegistryService.register(registration);
    }

    @GetMapping("/{appId}")
    public ApplicationView getApplication(@PathVariable String appId) {
        return appRegistryService.getApplication(appId);
    }

    @GetMapping("/{appId}/tenants")
    public List<BindingView> listBindings(@PathVariable String appId) {
        return appRegistryService.listBindings(appId);
    }

    @PostMapping("/{appId}/tenants")
    public BindingView bindTenant(@PathVariable String appId,
                                  @RequestBody TenantBindingRequest body) {
        return appRegistryService.bindTenant(appId, body == null ? null : body.tenantId());
    }

    @PostMapping("/{appId}/tenants/{tenantId}/unbind")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void unbindTenant(@PathVariable String appId, @PathVariable String tenantId) {
        appRegistryService.unbindTenant(appId, tenantId);
    }

    /**
     * 访问判定：允许返回 204，拒绝统一返回 403（不区分应用不存在、绑定不存在或已禁用）。
     */
    @GetMapping("/{appId}/tenants/{tenantId}/access")
    public ResponseEntity<Void> checkAccess(@PathVariable String appId, @PathVariable String tenantId) {
        if (!appRegistryService.checkAccess(appId, tenantId)) {
            throw new AppRegistryException("APP_ACCESS_DENIED", 403, "应用或租户未获准访问交易接口");
        }
        return ResponseEntity.noContent().build();
    }
}
