package com.acme.trade.product.interfaces.rest;

import com.acme.trade.product.application.ProductApplicationService;
import com.acme.trade.product.application.command.ProductCommands.LifecycleCommand;
import com.acme.trade.product.application.command.ProductCommands.ProductCreate;
import com.acme.trade.product.application.command.ProductCommands.ProductUpdate;
import com.acme.trade.product.application.command.ProductCommands.SkuCreate;
import com.acme.trade.product.application.command.ProductCommands.SkuUpdate;
import com.acme.trade.product.application.view.ProductViews.PageView;
import com.acme.trade.product.application.view.ProductViews.ProductDetail;
import com.acme.trade.product.domain.model.ProductModels.Product;
import com.acme.trade.product.domain.model.ProductModels.Sku;
import com.acme.trade.product.interfaces.rest.support.RequestContextResolver;
import com.acme.trade.shared.context.AppContext;
import com.acme.trade.shared.error.BusinessException;
import com.acme.trade.shared.error.TradeErrorCode;
import com.acme.trade.shared.util.Hashing;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/**
 * 商品（4）+ SKU（3）+ 生命周期（5）接口，共 12 个。
 */
@RestController
@RequestMapping("/api/v1")
public class ProductController {

    private final ProductApplicationService productService;
    private final RequestContextResolver contextResolver;
    private final ObjectMapper objectMapper;

    public ProductController(ProductApplicationService productService,
                             RequestContextResolver contextResolver,
                             ObjectMapper objectMapper) {
        this.productService = productService;
        this.contextResolver = contextResolver;
        this.objectMapper = objectMapper;
    }

    // ============================ 商品 SPU ============================

    @PostMapping("/products")
    public ResponseEntity<ProductDetail> createProduct(
            HttpServletRequest request,
            @RequestHeader(value = "Idempotency-Key", required = false) String idempotencyKey,
            @RequestBody String rawBody) {
        AppContext ctx = contextResolver.resolve(request);
        ProductCreate command;
        try {
            command = objectMapper.readValue(rawBody, ProductCreate.class);
        } catch (Exception e) {
            throw new BusinessException(TradeErrorCode.VALIDATION_ERROR, "请求体无法解析为商品创建命令");
        }
        // 用原始字节摘要作为幂等指纹，保证重放字节一致时指纹必然一致。
        String requestHash = Hashing.sha256Hex(rawBody);
        ProductDetail detail = productService.createProduct(ctx, command, requestHash,
                idempotencyKey, contextResolver.resolveOperator(request, ctx));
        // 统一返回 201（幂等重放也返回 201，调用方以 productId 相同判定重放）。
        return ResponseEntity.status(HttpStatus.CREATED).body(detail);
    }

    @GetMapping("/products")
    public PageView<Product> searchProducts(
            HttpServletRequest request,
            @RequestParam(name = "page", defaultValue = "0") int page,
            @RequestParam(name = "size", defaultValue = "20") int size,
            @RequestParam(name = "status", required = false) String status,
            @RequestParam(name = "categoryId", required = false) String categoryId,
            @RequestParam(name = "keyword", required = false) String keyword) {
        return productService.searchProducts(contextResolver.resolve(request),
                page, size, status, categoryId, keyword);
    }

    @GetMapping("/products/{productId}")
    public ProductDetail getProduct(HttpServletRequest request, @PathVariable String productId) {
        return productService.getProductDetail(contextResolver.resolve(request), productId);
    }

    @PutMapping("/products/{productId}")
    public ProductDetail updateProduct(
            HttpServletRequest request,
            @PathVariable String productId,
            @RequestBody ProductUpdate body,
            @RequestHeader(value = "If-Match", required = false) String ifMatch) {
        AppContext ctx = contextResolver.resolve(request);
        ProductUpdate command = body;
        if (body != null && body.version() == null) {
            Long ifMatchVersion = parseIfMatch(ifMatch);
            if (ifMatchVersion != null) {
                command = new ProductUpdate(body.name(), body.description(), body.categoryId(),
                        body.brandName(), ifMatchVersion);
            }
        }
        return productService.updateProduct(ctx, productId, command);
    }

    // ============================ SKU ============================

    @PostMapping("/products/{productId}/skus")
    @ResponseStatus(HttpStatus.CREATED)
    public Sku createSku(HttpServletRequest request,
                         @PathVariable String productId,
                         @RequestBody SkuCreate body) {
        return productService.createSku(contextResolver.resolve(request), productId, body);
    }

    @GetMapping("/skus/{skuId}")
    public Sku getSku(HttpServletRequest request, @PathVariable String skuId) {
        return productService.getSku(contextResolver.resolve(request), skuId);
    }

    @PutMapping("/skus/{skuId}")
    public Sku updateSku(HttpServletRequest request,
                         @PathVariable String skuId,
                         @RequestBody SkuUpdate body) {
        return productService.updateSku(contextResolver.resolve(request), skuId, body);
    }

    // ============================ 生命周期 ============================

    @PostMapping("/products/{productId}/submit-review")
    public ProductDetail submitReview(HttpServletRequest request,
                                      @PathVariable String productId,
                                      @RequestBody(required = false) LifecycleCommand body) {
        return transition(request, productId, "submit-review", body);
    }

    @PostMapping("/products/{productId}/approve")
    public ProductDetail approve(HttpServletRequest request,
                                  @PathVariable String productId,
                                  @RequestBody(required = false) LifecycleCommand body) {
        return transition(request, productId, "approve", body);
    }

    @PostMapping("/products/{productId}/reject")
    public ProductDetail reject(HttpServletRequest request,
                                @PathVariable String productId,
                                @RequestBody(required = false) LifecycleCommand body) {
        return transition(request, productId, "reject", body);
    }

    @PostMapping("/products/{productId}/publish")
    public ProductDetail publish(HttpServletRequest request,
                                  @PathVariable String productId,
                                  @RequestBody(required = false) LifecycleCommand body) {
        return transition(request, productId, "publish", body);
    }

    @PostMapping("/products/{productId}/off-shelf")
    public ProductDetail offShelf(HttpServletRequest request,
                                  @PathVariable String productId,
                                  @RequestBody(required = false) LifecycleCommand body) {
        return transition(request, productId, "off-shelf", body);
    }

    private ProductDetail transition(HttpServletRequest request, String productId,
                                     String action, LifecycleCommand body) {
        AppContext ctx = contextResolver.resolve(request);
        return productService.transition(ctx, productId, action, body,
                contextResolver.resolveOperator(request, ctx));
    }

    private Long parseIfMatch(String ifMatch) {
        if (ifMatch == null || ifMatch.isBlank()) {
            return null;
        }
        String value = ifMatch.trim().replace("\"", "").replace("W/", "");
        try {
            return Long.parseLong(value);
        } catch (NumberFormatException e) {
            return null;
        }
    }
}
