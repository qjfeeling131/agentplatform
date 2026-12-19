package com.acme.trade.payment.interfaces.rest;

import com.acme.trade.payment.application.ReconciliationApplicationService;
import com.acme.trade.payment.application.view.PageView;
import com.acme.trade.payment.application.view.ReconciliationBatchDetailView;
import com.acme.trade.payment.application.view.ReconciliationBatchView;
import com.acme.trade.payment.interfaces.rest.dto.ReconciliationBatchRequest;
import com.acme.trade.payment.interfaces.rest.support.RequestContextResolver;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * 支付对账接口。
 */
@RestController
@RequestMapping("/api/v1/reconciliation")
public class ReconciliationController {

    private final ReconciliationApplicationService reconciliationService;
    private final RequestContextResolver contextResolver;

    public ReconciliationController(ReconciliationApplicationService reconciliationService,
                                    RequestContextResolver contextResolver) {
        this.reconciliationService = reconciliationService;
        this.contextResolver = contextResolver;
    }

    @PostMapping("/batches")
    public ReconciliationBatchView createBatch(@Valid @RequestBody ReconciliationBatchRequest request,
                                               HttpServletRequest httpRequest) {
        return reconciliationService.createBatch(
                contextResolver.resolve(httpRequest), request.bizDate(), request.channelCode());
    }

    @GetMapping("/batches")
    public PageView<ReconciliationBatchView> listBatches(
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size,
            @RequestParam(required = false) String bizDate,
            @RequestParam(required = false) String channelCode,
            HttpServletRequest httpRequest) {
        return reconciliationService.listBatches(
                contextResolver.resolve(httpRequest), page, size, bizDate, channelCode);
    }

    @GetMapping("/batches/{batchNo}")
    public ReconciliationBatchDetailView getBatch(@PathVariable String batchNo,
                                                  HttpServletRequest httpRequest) {
        return reconciliationService.getBatchDetail(contextResolver.resolve(httpRequest), batchNo);
    }
}
