package com.acme.trade.payment.interfaces.rest;

import com.acme.trade.payment.application.PaymentApplicationService;
import com.acme.trade.payment.application.command.ClosePaymentCommand;
import com.acme.trade.payment.application.view.PayResultView;
import com.acme.trade.payment.application.view.PaymentStatusView;
import com.acme.trade.payment.application.view.PaymentView;
import com.acme.trade.payment.interfaces.rest.dto.ClosePaymentRequest;
import com.acme.trade.payment.interfaces.rest.dto.CreatePaymentRequest;
import com.acme.trade.payment.interfaces.rest.dto.PayRequest;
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
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/**
 * 公共支付中心支付接口。控制器只做协议转换。
 */
@RestController
@RequestMapping("/api/v1/payments")
public class PaymentController {

    private static final String HEADER_IDEMPOTENCY_KEY = "Idempotency-Key";

    private final PaymentApplicationService paymentApplicationService;
    private final RequestContextResolver contextResolver;

    public PaymentController(PaymentApplicationService paymentApplicationService,
                             RequestContextResolver contextResolver) {
        this.paymentApplicationService = paymentApplicationService;
        this.contextResolver = contextResolver;
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public PaymentView createPayment(
            @Valid @RequestBody CreatePaymentRequest request,
            @RequestHeader(value = HEADER_IDEMPOTENCY_KEY, required = false) String idempotencyKey,
            HttpServletRequest httpRequest) {
        AppContext context = contextResolver.resolve(httpRequest);
        return paymentApplicationService.createPayment(context, request.toCommand(),
                requireIdempotencyKey(idempotencyKey));
    }

    @GetMapping("/{paymentNo}")
    public PaymentView getPayment(@PathVariable String paymentNo, HttpServletRequest httpRequest) {
        return paymentApplicationService.getPayment(contextResolver.resolve(httpRequest), paymentNo);
    }

    @GetMapping("/{paymentNo}/status")
    public PaymentStatusView getStatus(@PathVariable String paymentNo, HttpServletRequest httpRequest) {
        return paymentApplicationService.getStatus(contextResolver.resolve(httpRequest), paymentNo);
    }

    @PostMapping("/{paymentNo}/pay")
    public PayResultView pay(@PathVariable String paymentNo,
                             @Valid @RequestBody(required = false) PayRequest request,
                             HttpServletRequest httpRequest) {
        AppContext context = contextResolver.resolve(httpRequest);
        PayRequest body = request == null ? new PayRequest(null, null, null, null) : request;
        return paymentApplicationService.pay(context, paymentNo, body.toCommand());
    }

    @PostMapping("/{paymentNo}/close")
    public PaymentView close(@PathVariable String paymentNo,
                             @Valid @RequestBody ClosePaymentRequest request,
                             HttpServletRequest httpRequest) {
        AppContext context = contextResolver.resolve(httpRequest);
        return paymentApplicationService.closePayment(context,
                new ClosePaymentCommand(paymentNo, request.reason()));
    }

    private String requireIdempotencyKey(String idempotencyKey) {
        if (idempotencyKey == null || idempotencyKey.isBlank()) {
            throw new BusinessException(TradeErrorCode.VALIDATION_ERROR,
                    "创建支付单必须携带 " + HEADER_IDEMPOTENCY_KEY + " 请求头");
        }
        return idempotencyKey;
    }
}
