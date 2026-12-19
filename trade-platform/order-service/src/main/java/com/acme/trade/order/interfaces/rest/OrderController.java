package com.acme.trade.order.interfaces.rest;

import com.acme.trade.order.application.OrderApplicationService;
import com.acme.trade.order.application.command.CancelOrderCommand;
import com.acme.trade.order.application.command.CloseOrderCommand;
import com.acme.trade.order.application.view.OrderStatusView;
import com.acme.trade.order.application.view.OrderSummaryView;
import com.acme.trade.order.application.view.OrderView;
import com.acme.trade.order.application.view.PageView;
import com.acme.trade.order.application.view.RefundView;
import com.acme.trade.order.interfaces.rest.dto.CancelOrderRequest;
import com.acme.trade.order.interfaces.rest.dto.CloseOrderRequest;
import com.acme.trade.order.interfaces.rest.dto.CreateOrderRequest;
import com.acme.trade.order.interfaces.rest.dto.QueryOrderRequest;
import com.acme.trade.order.interfaces.rest.support.QueryTimeParser;
import com.acme.trade.order.interfaces.rest.support.RequestContextResolver;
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

import java.util.List;

/**
 * 公共订单中心 REST 接口。控制器只做协议转换，不含业务逻辑。
 */
@RestController
@RequestMapping("/api/v1/orders")
public class OrderController {

    private static final String HEADER_IDEMPOTENCY_KEY = "Idempotency-Key";

    private final OrderApplicationService orderApplicationService;
    private final RequestContextResolver contextResolver;

    public OrderController(OrderApplicationService orderApplicationService,
                           RequestContextResolver contextResolver) {
        this.orderApplicationService = orderApplicationService;
        this.contextResolver = contextResolver;
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public OrderView createOrder(
            @Valid @RequestBody CreateOrderRequest request,
            @RequestHeader(value = HEADER_IDEMPOTENCY_KEY, required = false) String idempotencyKey,
            HttpServletRequest httpRequest) {
        AppContext context = contextResolver.resolve(httpRequest);
        return orderApplicationService.createOrder(context, request.toCommand(), requireIdempotencyKey(idempotencyKey));
    }

    @GetMapping
    public PageView<OrderSummaryView> listOrders(
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size,
            @RequestParam(required = false) String orderNo,
            @RequestParam(required = false) String bizOrderNo,
            @RequestParam(required = false) String status,
            @RequestParam(required = false) String externalUserId,
            @RequestParam(required = false) String from,
            @RequestParam(required = false) String to,
            HttpServletRequest httpRequest) {
        AppContext context = contextResolver.resolve(httpRequest);
        return orderApplicationService.searchOrders(context, page, size, orderNo, bizOrderNo, status,
                externalUserId, QueryTimeParser.parseFrom(from), QueryTimeParser.parseTo(to));
    }

    @GetMapping("/{orderNo}")
    public OrderView getOrder(@PathVariable String orderNo, HttpServletRequest httpRequest) {
        return orderApplicationService.getOrder(contextResolver.resolve(httpRequest), orderNo);
    }

    @GetMapping("/{orderNo}/status")
    public OrderStatusView getStatus(@PathVariable String orderNo, HttpServletRequest httpRequest) {
        return orderApplicationService.getStatus(contextResolver.resolve(httpRequest), orderNo);
    }

    @PostMapping("/{orderNo}/cancel")
    public OrderView cancelOrder(@PathVariable String orderNo,
                                 @Valid @RequestBody CancelOrderRequest request,
                                 HttpServletRequest httpRequest) {
        AppContext context = contextResolver.resolve(httpRequest);
        return orderApplicationService.cancelOrder(context,
                new CancelOrderCommand(orderNo, request.reason(), request.operator()));
    }

    @PostMapping("/{orderNo}/close")
    public OrderView closeOrder(@PathVariable String orderNo,
                                @Valid @RequestBody CloseOrderRequest request,
                                HttpServletRequest httpRequest) {
        AppContext context = contextResolver.resolve(httpRequest);
        return orderApplicationService.closeOrder(context, new CloseOrderCommand(orderNo, request.reason()));
    }

    @GetMapping("/{orderNo}/refunds")
    public List<RefundView> listRefunds(@PathVariable String orderNo, HttpServletRequest httpRequest) {
        return orderApplicationService.listRefunds(contextResolver.resolve(httpRequest), orderNo);
    }

    @PostMapping("/query")
    public OrderView queryByBizOrderNo(@Valid @RequestBody QueryOrderRequest request,
                                       HttpServletRequest httpRequest) {
        return orderApplicationService.findByBizOrderNo(
                contextResolver.resolve(httpRequest), request.bizOrderNo());
    }

    private String requireIdempotencyKey(String idempotencyKey) {
        if (idempotencyKey == null || idempotencyKey.isBlank()) {
            throw new BusinessException(TradeErrorCode.VALIDATION_ERROR,
                    "创建订单必须携带 " + HEADER_IDEMPOTENCY_KEY + " 请求头");
        }
        return idempotencyKey;
    }
}
