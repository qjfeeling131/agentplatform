package com.acme.trade.payment.interfaces.rest;

import com.acme.trade.payment.application.RefundApplicationService;
import com.acme.trade.payment.application.view.PageView;
import com.acme.trade.payment.application.view.RefundView;
import com.acme.trade.payment.interfaces.rest.dto.CreateRefundRequest;
import com.acme.trade.payment.interfaces.rest.support.QueryTimeParser;
import com.acme.trade.payment.interfaces.rest.support.RequestContextResolver;
import com.acme.trade.shared.context.AppContext;
import com.acme.trade.shared.error.BusinessException;
import com.acme.trade.shared.error.TradeErrorCode;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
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

import java.util.Map;

/**
 * 公共支付中心退款接口。
 */
@RestController
@RequestMapping("/api/v1/refunds")
public class RefundController {

    private static final String HEADER_IDEMPOTENCY_KEY = "Idempotency-Key";

    private final RefundApplicationService refundApplicationService;
    private final RequestContextResolver contextResolver;

    public RefundController(RefundApplicationService refundApplicationService,
                            RequestContextResolver contextResolver) {
        this.refundApplicationService = refundApplicationService;
        this.contextResolver = contextResolver;
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public RefundView createRefund(
            @Valid @RequestBody CreateRefundRequest request,
            @RequestHeader(value = HEADER_IDEMPOTENCY_KEY, required = false) String idempotencyKey,
            HttpServletRequest httpRequest) {
        AppContext context = contextResolver.resolve(httpRequest);
        return refundApplicationService.createRefund(context, request.toCommand(),
                requireIdempotencyKey(idempotencyKey));
    }

    @GetMapping
    public PageView<RefundView> listRefunds(
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size,
            @RequestParam(required = false) String refundNo,
            @RequestParam(required = false) String paymentNo,
            @RequestParam(required = false) String orderNo,
            @RequestParam(required = false) String status,
            @RequestParam(required = false) String from,
            @RequestParam(required = false) String to,
            HttpServletRequest httpRequest) {
        AppContext context = contextResolver.resolve(httpRequest);
        return refundApplicationService.searchRefunds(context, page, size, refundNo, paymentNo,
                orderNo, status, QueryTimeParser.parseFrom(from), QueryTimeParser.parseTo(to));
    }

    @GetMapping("/{refundNo}")
    public RefundView getRefund(@PathVariable String refundNo, HttpServletRequest httpRequest) {
        return refundApplicationService.getRefund(contextResolver.resolve(httpRequest), refundNo);
    }

    @GetMapping("/{refundNo}/status")
    public Map<String, String> getStatus(@PathVariable String refundNo, HttpServletRequest httpRequest) {
        String status = refundApplicationService.getRefundStatus(
                contextResolver.resolve(httpRequest), refundNo);
        return Map.of("refundNo", refundNo, "status", status);
    }

    private String requireIdempotencyKey(String idempotencyKey) {
        if (idempotencyKey == null || idempotencyKey.isBlank()) {
            throw new BusinessException(TradeErrorCode.VALIDATION_ERROR,
                    "创建退款单必须携带 " + HEADER_IDEMPOTENCY_KEY + " 请求头");
        }
        return idempotencyKey;
    }
}
