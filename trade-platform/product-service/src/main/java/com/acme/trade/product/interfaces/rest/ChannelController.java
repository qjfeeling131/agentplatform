package com.acme.trade.product.interfaces.rest;

import com.acme.trade.product.application.ChannelApplicationService;
import com.acme.trade.product.application.command.ProductCommands.GrantCreate;
import com.acme.trade.product.domain.model.ProductModels.ChannelProduct;
import com.acme.trade.product.domain.model.ProductModels.Grant;
import com.acme.trade.product.interfaces.rest.support.RequestContextResolver;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/**
 * 渠道授权（3）+ 渠道商品目录（1）接口。
 */
@RestController
@RequestMapping("/api/v1")
public class ChannelController {

    private final ChannelApplicationService channelService;
    private final RequestContextResolver contextResolver;

    public ChannelController(ChannelApplicationService channelService,
                             RequestContextResolver contextResolver) {
        this.channelService = channelService;
        this.contextResolver = contextResolver;
    }

    @PostMapping("/product-grants")
    @ResponseStatus(HttpStatus.CREATED)
    public Grant createGrant(HttpServletRequest request, @RequestBody GrantCreate body) {
        var ctx = contextResolver.resolve(request);
        return channelService.createGrant(ctx, body, contextResolver.resolveOperator(request, ctx));
    }

    @GetMapping("/product-grants")
    public List<Grant> listGrants(HttpServletRequest request,
                                  @RequestParam(name = "channelCode", required = false) String channelCode,
                                  @RequestParam(name = "appId", required = false) String appId,
                                  @RequestParam(name = "productId", required = false) String productId,
                                  @RequestParam(name = "status", required = false) String status) {
        return channelService.listGrants(contextResolver.resolve(request),
                channelCode, appId, productId, status);
    }

    @PostMapping("/product-grants/{grantId}/revoke")
    public Grant revokeGrant(HttpServletRequest request, @PathVariable String grantId) {
        var ctx = contextResolver.resolve(request);
        return channelService.revokeGrant(ctx, grantId, contextResolver.resolveOperator(request, ctx));
    }

    @GetMapping("/channel/products")
    public List<ChannelProduct> channelProducts(HttpServletRequest request,
                                                @RequestParam("channelCode") String channelCode,
                                                @RequestParam(name = "appId", required = false) String appId) {
        return channelService.channelProducts(contextResolver.resolve(request), channelCode, appId);
    }
}
