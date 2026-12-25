package com.acme.trade.product.interfaces.rest;

import com.acme.trade.product.application.CatalogVerificationApplicationService;
import com.acme.trade.product.application.CatalogVerificationApplicationService.VerifyRequest;
import com.acme.trade.product.application.CatalogVerificationApplicationService.VerifyResponse;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * 订单中心下单前目录强校验内部入口（P-006/P-007/P-008）。
 *
 * <p>路径位于 /internal/v1/catalog/**，由 {@code InternalCatalogSecretFilter} 校验
 * X-Internal-Secret（与订单/支付内部共享密钥一致），不对外暴露，也不经过面向网关的
 * X-App-Id 强制解析：应用身份优先取请求体，缺失时回退 X-App-Id/X-Tenant-Id 请求头。</p>
 */
@RestController
@RequestMapping("/internal/v1/catalog")
public class InternalCatalogVerificationController {

    private final CatalogVerificationApplicationService verificationService;

    public InternalCatalogVerificationController(
            CatalogVerificationApplicationService verificationService) {
        this.verificationService = verificationService;
    }

    @PostMapping(value = "/verify-items", consumes = MediaType.APPLICATION_JSON_VALUE,
            produces = MediaType.APPLICATION_JSON_VALUE)
    public VerifyResponse verifyItems(HttpServletRequest httpRequest,
                                      @RequestBody VerifyRequest request) {
        String headerAppId = httpRequest.getHeader("X-App-Id");
        String headerTenantId = httpRequest.getHeader("X-Tenant-Id");
        return verificationService.verify(request, headerAppId, headerTenantId);
    }
}
