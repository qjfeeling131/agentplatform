package com.acme.trade.product.interfaces.rest;

import com.acme.trade.product.application.PricingApplicationService;
import com.acme.trade.product.application.command.ProductCommands.PriceCreate;
import com.acme.trade.product.application.command.ProductCommands.PriceListCreate;
import com.acme.trade.product.application.command.ProductCommands.QuoteRequest;
import com.acme.trade.product.application.command.ProductCommands.RuleCreate;
import com.acme.trade.product.application.command.ProductCommands.RuleUpdate;
import com.acme.trade.product.application.view.ProductViews.RuleValidationView;
import com.acme.trade.product.domain.model.ProductModels.PriceList;
import com.acme.trade.product.domain.model.ProductModels.PriceQuote;
import com.acme.trade.product.domain.model.ProductModels.PriceRule;
import com.acme.trade.product.domain.model.ProductModels.ProductPrice;
import com.acme.trade.product.domain.model.ProductModels.RuleVersion;
import com.acme.trade.product.interfaces.rest.support.RequestContextResolver;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/**
 * 价格表（2）+ 价格（1）+ 规则（5）+ 报价（2）接口，共 10 个。
 */
@RestController
@RequestMapping("/api/v1")
public class PricingController {

    private final PricingApplicationService pricingService;
    private final RequestContextResolver contextResolver;

    public PricingController(PricingApplicationService pricingService,
                             RequestContextResolver contextResolver) {
        this.pricingService = pricingService;
        this.contextResolver = contextResolver;
    }

    // ============================ 价格表 ============================

    @PostMapping("/price-lists")
    @ResponseStatus(HttpStatus.CREATED)
    public PriceList createPriceList(HttpServletRequest request, @RequestBody PriceListCreate body) {
        return pricingService.createPriceList(contextResolver.resolve(request), body);
    }

    @GetMapping("/price-lists")
    public List<PriceList> listPriceLists(HttpServletRequest request) {
        return pricingService.listPriceLists(contextResolver.resolve(request));
    }

    // ============================ SKU 价格 ============================

    @PostMapping("/price-lists/{priceListId}/prices")
    @ResponseStatus(HttpStatus.CREATED)
    public ProductPrice upsertPrice(HttpServletRequest request,
                                    @PathVariable String priceListId,
                                    @RequestBody PriceCreate body) {
        return pricingService.upsertPrice(contextResolver.resolve(request), priceListId, body);
    }

    // ============================ 定价规则 ============================

    @PostMapping("/price-rules")
    @ResponseStatus(HttpStatus.CREATED)
    public PriceRule createRule(HttpServletRequest request, @RequestBody RuleCreate body) {
        return pricingService.createRule(contextResolver.resolve(request), body);
    }

    @PutMapping("/price-rules/{ruleId}")
    public PriceRule updateRule(HttpServletRequest request,
                                @PathVariable String ruleId,
                                @RequestBody RuleUpdate body) {
        return pricingService.updateRule(contextResolver.resolve(request), ruleId, body);
    }

    @PostMapping("/price-rules/{ruleId}/validate")
    public RuleValidationView validateRule(HttpServletRequest request, @PathVariable String ruleId) {
        return pricingService.validateRule(contextResolver.resolve(request), ruleId);
    }

    @PostMapping("/price-rules/{ruleId}/publish")
    public PriceRule publishRule(HttpServletRequest request, @PathVariable String ruleId) {
        var ctx = contextResolver.resolve(request);
        return pricingService.publishRule(ctx, ruleId, contextResolver.resolveOperator(request, ctx));
    }

    @GetMapping("/price-rules/{ruleId}/versions")
    public List<RuleVersion> listRuleVersions(HttpServletRequest request, @PathVariable String ruleId) {
        return pricingService.listRuleVersions(contextResolver.resolve(request), ruleId);
    }

    // ============================ 报价 ============================

    @PostMapping("/prices/quote")
    @ResponseStatus(HttpStatus.CREATED)
    public PriceQuote quote(HttpServletRequest request, @RequestBody QuoteRequest body) {
        return pricingService.quote(contextResolver.resolve(request), body);
    }

    @GetMapping("/prices/quotes/{quoteId}")
    public PriceQuote getQuote(HttpServletRequest request, @PathVariable String quoteId) {
        return pricingService.getQuote(contextResolver.resolve(request), quoteId);
    }
}
