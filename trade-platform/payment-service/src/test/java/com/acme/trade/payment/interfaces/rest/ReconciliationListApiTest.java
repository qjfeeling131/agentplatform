package com.acme.trade.payment.interfaces.rest;

import com.acme.trade.payment.application.ReconciliationApplicationService;
import com.acme.trade.payment.domain.model.ClientContext;
import com.acme.trade.payment.domain.model.CreatePaymentSpec;
import com.acme.trade.payment.domain.model.PaymentOrder;
import com.acme.trade.payment.domain.port.PaymentOrderRepository;
import com.acme.trade.shared.context.AppContext;
import com.acme.trade.shared.money.Money;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;

import java.time.Instant;
import java.util.UUID;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * 对账批次列表/详情 API 集成测试。批次通过应用服务真实落 H2，
 * 支付流水通过领域仓储造数，验证明细分摊、筛选、分页、隔离与 NOT_FOUND。
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.MOCK)
@AutoConfigureMockMvc
@ActiveProfiles("test")
class ReconciliationListApiTest {

    private static final String APP_ID = "APP-IT-REC";
    private static final String MERCHANT_ID = "MERCHANT_DEFAULT";
    private static final String BIZ_DATE = "2026-03-16";
    private static final Instant WITHIN_DAY = Instant.parse("2026-03-16T09:00:00Z");

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ReconciliationApplicationService reconciliationService;

    @Autowired
    private PaymentOrderRepository paymentOrderRepository;

    @Test
    void batchPagingAndFilters() throws Exception {
        String tenant = uniqueTenant();
        AppContext context = context(tenant);
        reconciliationService.createBatch(context, BIZ_DATE, "MOCK");
        reconciliationService.createBatch(context, BIZ_DATE, "ALIPAY");
        reconciliationService.createBatch(context, "2026-03-17", "MOCK");

        mockMvc.perform(get("/api/v1/reconciliation/batches")
                        .header("X-App-Id", APP_ID).header("X-Tenant-Id", tenant)
                        .param("page", "0").param("size", "2"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.page").value(0))
                .andExpect(jsonPath("$.size").value(2))
                .andExpect(jsonPath("$.total").value(3))
                .andExpect(jsonPath("$.items.length()").value(2))
                .andExpect(jsonPath("$.items[0].batchNo").isNotEmpty());

        mockMvc.perform(get("/api/v1/reconciliation/batches")
                        .header("X-App-Id", APP_ID).header("X-Tenant-Id", tenant)
                        .param("bizDate", BIZ_DATE))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.total").value(2));

        mockMvc.perform(get("/api/v1/reconciliation/batches")
                        .header("X-App-Id", APP_ID).header("X-Tenant-Id", tenant)
                        .param("channelCode", "ALIPAY"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.total").value(1))
                .andExpect(jsonPath("$.items[0].channelCode").value("ALIPAY"));

        mockMvc.perform(get("/api/v1/reconciliation/batches")
                        .header("X-App-Id", APP_ID).header("X-Tenant-Id", tenant)
                        .param("bizDate", BIZ_DATE).param("channelCode", "MOCK"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.total").value(1))
                .andExpect(jsonPath("$.items[0].bizDate").value(BIZ_DATE))
                .andExpect(jsonPath("$.items[0].channelCode").value("MOCK"));
    }

    @Test
    void batchDetailContainsDetailsAndUnknownReturnsNotFound() throws Exception {
        String tenant = uniqueTenant();
        AppContext context = context(tenant);

        // 一笔账期内成功支付 → MATCHED；一笔账期内未完成支付 → UNRESOLVED
        insertPayment(tenant, "PAY-REC-SUCC", "ORD-REC-SUCC", true);
        insertPayment(tenant, "PAY-REC-OPEN", "ORD-REC-OPEN", false);

        String batchNo = reconciliationService.createBatch(context, BIZ_DATE, "MOCK").batchNo();

        mockMvc.perform(get("/api/v1/reconciliation/batches/{batchNo}", batchNo)
                        .header("X-App-Id", APP_ID).header("X-Tenant-Id", tenant))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.batchNo").value(batchNo))
                .andExpect(jsonPath("$.bizDate").value(BIZ_DATE))
                .andExpect(jsonPath("$.channelCode").value("MOCK"))
                .andExpect(jsonPath("$.totalCount").value(2))
                .andExpect(jsonPath("$.matchedCount").value(1))
                .andExpect(jsonPath("$.mismatchedCount").value(1))
                .andExpect(jsonPath("$.details.length()").value(2))
                .andExpect(jsonPath("$.details[0].paymentNo").value("PAY-REC-SUCC"))
                .andExpect(jsonPath("$.details[0].diffType").value("MATCHED"))
                .andExpect(jsonPath("$.details[0].localAmount").value(10000))
                .andExpect(jsonPath("$.details[1].paymentNo").value("PAY-REC-OPEN"))
                .andExpect(jsonPath("$.details[1].diffType").value("UNRESOLVED"));

        // 未知批次 → NOT_FOUND 业务错误码
        mockMvc.perform(get("/api/v1/reconciliation/batches/{batchNo}", "REC-UNKNOWN-NO")
                        .header("X-App-Id", APP_ID).header("X-Tenant-Id", tenant))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("T404001"));

        // 跨租户访问批次详情同样 NOT_FOUND（不泄漏存在性）
        mockMvc.perform(get("/api/v1/reconciliation/batches/{batchNo}", batchNo)
                        .header("X-App-Id", APP_ID).header("X-Tenant-Id", uniqueTenant()))
                .andExpect(status().isNotFound());
    }

    private void insertPayment(String tenant, String paymentNo, String orderNo, boolean succeeded) {
        PaymentOrder payment = PaymentOrder.create(new CreatePaymentSpec(
                        paymentNo, orderNo, APP_ID, tenant, MERCHANT_ID, "MOCK", "JSAPI",
                        Money.of(10_000L, "CNY"), ClientContext.empty()),
                WITHIN_DAY, "EVT-C-" + paymentNo);
        if (succeeded) {
            payment.markPaying(WITHIN_DAY);
            payment.succeed(Money.of(10_000L, "CNY"), WITHIN_DAY, WITHIN_DAY, "EVT-S-" + paymentNo);
        }
        paymentOrderRepository.insert(payment);
    }

    private AppContext context(String tenant) {
        return new AppContext(APP_ID, tenant, "TRACE-IT-REC");
    }

    private static String uniqueTenant() {
        return "T" + UUID.randomUUID().toString().replace("-", "").substring(0, 12);
    }
}
