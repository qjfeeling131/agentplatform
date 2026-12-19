package com.acme.trade.product.interfaces.rest;

import com.acme.trade.product.application.CatalogApplicationService;
import com.acme.trade.product.application.command.ProductCommands.AttributeCreate;
import com.acme.trade.product.application.command.ProductCommands.CategoryCreate;
import com.acme.trade.product.application.command.ProductCommands.CategoryUpdate;
import com.acme.trade.product.domain.model.ProductModels.AttributeDef;
import com.acme.trade.product.domain.model.ProductModels.Category;
import com.acme.trade.product.interfaces.rest.support.RequestContextResolver;
import com.acme.trade.shared.context.AppContext;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/**
 * 类目（4）+ 属性（2）接口。
 */
@RestController
@RequestMapping("/api/v1")
public class CatalogController {

    private final CatalogApplicationService catalogService;
    private final RequestContextResolver contextResolver;

    public CatalogController(CatalogApplicationService catalogService,
                             RequestContextResolver contextResolver) {
        this.catalogService = catalogService;
        this.contextResolver = contextResolver;
    }

    @PostMapping("/categories")
    @ResponseStatus(HttpStatus.CREATED)
    public Category createCategory(HttpServletRequest request, @RequestBody CategoryCreate body) {
        return catalogService.createCategory(contextResolver.resolve(request), body);
    }

    @GetMapping("/categories")
    public List<Category> listCategories(HttpServletRequest request,
                                         @RequestParam(name = "parentId", required = false) String parentId) {
        return catalogService.listCategories(contextResolver.resolve(request), parentId);
    }

    @GetMapping("/categories/{categoryId}")
    public Category getCategory(HttpServletRequest request, @PathVariable String categoryId) {
        return catalogService.getCategory(contextResolver.resolve(request), categoryId);
    }

    @PutMapping("/categories/{categoryId}")
    public Category updateCategory(HttpServletRequest request,
                                   @PathVariable String categoryId,
                                   @RequestBody CategoryUpdate body) {
        return catalogService.updateCategory(contextResolver.resolve(request), categoryId, body);
    }

    @PostMapping("/attributes")
    @ResponseStatus(HttpStatus.CREATED)
    public AttributeDef createAttribute(HttpServletRequest request, @RequestBody AttributeCreate body) {
        return catalogService.createAttribute(contextResolver.resolve(request), body);
    }

    @GetMapping("/attributes")
    public List<AttributeDef> listAttributes(HttpServletRequest request) {
        return catalogService.listAttributes(contextResolver.resolve(request));
    }
}
