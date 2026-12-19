package com.acme.trade.app.interfaces.rest;

import com.acme.trade.app.application.AppRegistryService;
import com.acme.trade.app.application.AppRegistryService.AccessView;
import com.acme.trade.app.application.AppRegistryService.AppView;
import com.acme.trade.app.application.AppRegistryService.BindingView;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

@RestController
@RequestMapping("/internal/v1/apps")
@Validated
public class AppController {

    private final AppRegistryService appRegistryService;

    public AppController(AppRegistryService appRegistryService) {
        this.appRegistryService = appRegistryService;
    }

    @PostMapping
    public ResponseEntity<AppView> register(@Valid @RequestBody RegisterAppRequest request) {
        String status = request.status() == null || request.status().isBlank() ? "ACTIVE" : request.status();
        AppView app = appRegistryService.register(
                request.appId(), request.appName(), request.appType(), status, request.contact());
        return ResponseEntity.status(HttpStatus.CREATED).body(app);
    }

    @GetMapping("/{appId}")
    public AppView get(@PathVariable @Size(max = 64) String appId) {
        return appRegistryService.get(appId);
    }

    @PostMapping("/{appId}/tenants")
    public BindingView bind(@PathVariable @Size(max = 64) String appId,
                            @Valid @RequestBody BindTenantRequest request) {
        return appRegistryService.bind(appId, request.tenantId());
    }

    @PostMapping("/{appId}/tenants/{tenantId}/unbind")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void unbind(@PathVariable @Size(max = 64) String appId,
                       @PathVariable @Size(max = 64) String tenantId) {
        appRegistryService.unbind(appId, tenantId);
    }

    @GetMapping("/{appId}/tenants")
    public List<BindingView> bindings(@PathVariable @Size(max = 64) String appId) {
        return appRegistryService.bindings(appId);
    }

    @GetMapping("/{appId}/tenants/{tenantId}/access")
    public AccessView access(@PathVariable @Size(max = 64) String appId,
                             @PathVariable @Size(max = 64) String tenantId) {
        return appRegistryService.checkAccess(appId, tenantId);
    }

    public record RegisterAppRequest(
            @NotBlank @Size(max = 64) String appId,
            @NotBlank @Size(max = 128) String appName,
            @NotBlank @Size(max = 32) String appType,
            @Pattern(regexp = "ACTIVE|DISABLED") String status,
            @Size(max = 256) String contact) {
    }

    public record BindTenantRequest(@NotBlank @Size(max = 64) String tenantId) {
    }
}
