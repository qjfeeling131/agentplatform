package com.acme.trade.product.application;

import com.acme.trade.product.application.command.ProductCommands.GrantCreate;
import com.acme.trade.product.application.support.ProductPlatform;
import com.acme.trade.product.domain.model.ProductModels.AuditLog;
import com.acme.trade.product.domain.model.ProductModels.ChannelProduct;
import com.acme.trade.product.domain.model.ProductModels.Grant;
import com.acme.trade.product.domain.port.ProductStores.GrantStore;
import com.acme.trade.product.domain.port.ProductStores.ProductStore;
import com.acme.trade.shared.context.AppContext;
import com.acme.trade.shared.error.BusinessException;
import com.acme.trade.shared.error.TradeErrorCode;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.List;
import java.util.Map;

/**
 * 渠道授权与渠道商品目录用例。
 */
@Service
public class ChannelApplicationService {

    private final GrantStore grantStore;
    private final ProductStore productStore;
    private final ProductPlatform platform;

    public ChannelApplicationService(GrantStore grantStore,
                                     ProductStore productStore,
                                     ProductPlatform platform) {
        this.grantStore = grantStore;
        this.productStore = productStore;
        this.platform = platform;
    }

    @Transactional
    public Grant createGrant(AppContext ctx, GrantCreate cmd, String operator) {
        if (cmd == null || isBlank(cmd.productId()) || isBlank(cmd.channelCode())) {
            throw new BusinessException(TradeErrorCode.VALIDATION_ERROR, "productId 与 channelCode 不能为空");
        }
        productStore.findProduct(cmd.productId(), ctx.appId(), ctx.tenantId())
                .orElseThrow(() -> new BusinessException(TradeErrorCode.PRODUCT_NOT_FOUND));

        Instant now = platform.now();
        // 目标租户必填：未显式指定时默认授权方自己的租户，禁止生成隐式跨租户通配授权。
        String targetTenantId = isBlank(cmd.targetTenantId()) ? ctx.tenantId() : cmd.targetTenantId().trim();
        Grant grant = new Grant(
                platform.newId("GRT"), ctx.appId(), ctx.tenantId(), cmd.productId(),
                targetTenantId,
                isBlank(cmd.appId()) ? ctx.appId() : cmd.appId().trim(),
                cmd.channelCode().trim(),
                isBlank(cmd.permissionType()) ? "SELL" : cmd.permissionType(),
                "ACTIVE", cmd.validFrom(), cmd.validTo(),
                operator, now, now, 0L);
        Grant saved = grantStore.insertGrant(grant);

        platform.appendEvent(ctx, "PRODUCT_GRANT", saved.grantId(), "product.granted", Map.of(
                "productId", saved.productId(), "channelCode", saved.channelCode(),
                "targetAppId", saved.targetAppId() == null ? "" : saved.targetAppId()));
        return saved;
    }

    @Transactional(readOnly = true)
    public List<Grant> listGrants(AppContext ctx, String channelCode, String appId,
                                  String productId, String status) {
        return grantStore.listGrants(ctx.appId(), ctx.tenantId(), channelCode, appId, productId, status);
    }

    /**
     * 撤销授权。重复撤销按幂等处理：直接返回当前 REVOKED 视图。
     */
    @Transactional
    public Grant revokeGrant(AppContext ctx, String grantId, String operator) {
        Grant grant = grantStore.findGrant(grantId, ctx.appId(), ctx.tenantId())
                .orElseThrow(() -> new BusinessException(TradeErrorCode.GRANT_NOT_FOUND));
        if ("REVOKED".equals(grant.status())) {
            return grant;
        }
        grantStore.updateGrantStatus(grantId, ctx.appId(), ctx.tenantId(), "REVOKED");
        Instant now = platform.now();
        grantStore.insertAuditLog(new AuditLog(
                platform.newId("AUD"), ctx.appId(), ctx.tenantId(), "PRODUCT_GRANT", grantId,
                "GRANT_REVOKE", operator,
                platform.toJson(Map.of("status", grant.status())),
                platform.toJson(Map.of("status", "REVOKED")),
                ctx.traceId(), now));
        platform.appendEvent(ctx, "PRODUCT_GRANT", grantId, "product.grant_revoked",
                Map.of("productId", grant.productId()));
        return grantStore.findGrant(grantId, ctx.appId(), ctx.tenantId()).orElseThrow();
    }

    @Transactional(readOnly = true)
    public List<ChannelProduct> channelProducts(AppContext ctx, String channelCode, String appId) {
        if (isBlank(channelCode)) {
            throw new BusinessException(TradeErrorCode.VALIDATION_ERROR, "channelCode 不能为空");
        }
        String targetAppId = isBlank(appId) ? ctx.appId() : appId.trim();
        return grantStore.listChannelProducts(ctx.appId(), ctx.tenantId(),
                channelCode.trim(), targetAppId, platform.now());
    }

    private static boolean isBlank(String s) {
        return s == null || s.isBlank();
    }
}
