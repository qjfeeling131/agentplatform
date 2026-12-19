package com.acme.trade.payment.interfaces.rest;

import com.acme.trade.payment.domain.model.ClientContext;
import com.acme.trade.payment.domain.model.CreatePaymentSpec;
import com.acme.trade.payment.domain.model.CreateRefundSpec;
import com.acme.trade.payment.domain.model.PaymentOrder;
import com.acme.trade.payment.domain.model.RefundOrder;
import com.acme.trade.payment.domain.port.PaymentOrderRepository;
import com.acme.trade.payment.domain.port.RefundOrderRepository;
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
 * 支付单/退款单后台分页查询 API 集成测试：H2(PostgreSQL 兼容模式) + MockMvc 全栈验证。
 * 造数直接走领域工厂 + JDBC 仓储，避免依赖订单中心 HTTP 端口与真实渠道。
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.MOCK)
@AutoConfigureMockMvc
@ActiveProfiles("test")
class PaymentListApiTest {

    private static final String APP_ID = "APP-IT-PAY";
    private static final String MERCHANT_ID = "MERCHANT_DEFAULT";
    private static final Instant NOW = Instant.parse("2026-03-15T08:30:00Z");

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private PaymentOrderRepository paymentOrderRepository;

    @Autowired
    private RefundOrderRepository refundOrderRepository;

    @Test
    void paymentPagingAndFilters() throws Exception {
        String tenant = uniqueTenant();
        String pay1 = insertPayment(tenant, "PAY-IT-1", "ORD-IT-1", "MOCK", 10_000L, false);
        insertPayment(tenant, "PAY-IT-2", "ORD-IT-2", "MOCK", 20_000L, false);
        String pay3 = insertPayment(tenant, "PAY-IT-3", "ORD-IT-3", "ALIPAY", 30_000L, true);

        mockMvc.perform(get("/api/v1/payments")
                        .header("X-App-Id", APP_ID).header("X-Tenant-Id", tenant)
                        .param("page", "0").param("size", "2"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.page").value(0))
                .andExpect(jsonPath("$.size").value(2))
                .andExpect(jsonPath("$.total").value(3))
                .andExpect(jsonPath("$.items.length()").value(2))
                .andExpect(jsonPath("$.items[0].paymentNo").isNotEmpty())
                .andExpect(jsonPath("$.items[0].refundableAmount").isNumber());

        // 支付单号大小写不敏感模糊
        mockMvc.perform(get("/api/v1/payments")
                        .header("X-App-Id", APP_ID).header("X-Tenant-Id", tenant)
                        .param("paymentNo", "it-1"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.total").value(1))
                .andExpect(jsonPath("$.items[0].paymentNo").value(pay1));

        // 订单号模糊
        mockMvc.perform(get("/api/v1/payments")
                        .header("X-App-Id", APP_ID).header("X-Tenant-Id", tenant)
                        .param("orderNo", "ORD-IT-3"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.total").value(1))
                .andExpect(jsonPath("$.items[0].paymentNo").value(pay3));

        // 渠道精确匹配
        mockMvc.perform(get("/api/v1/payments")
                        .header("X-App-Id", APP_ID).header("X-Tenant-Id", tenant)
                        .param("channelCode", "MOCK"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.total").value(2));

        // 状态精确匹配
        mockMvc.perform(get("/api/v1/payments")
                        .header("X-App-Id", APP_ID).header("X-Tenant-Id", tenant)
                        .param("status", "SUCCEEDED"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.total").value(1))
                .andExpect(jsonPath("$.items[0].paymentNo").value(pay3))
                .andExpect(jsonPath("$.items[0].status").value("SUCCEEDED"));
    }

    @Test
    void paymentListIsolatedByContext() throws Exception {
        String tenant = uniqueTenant();
        insertPayment(tenant, "PAY-ISO-1", "ORD-ISO-1", "MOCK", 10_000L, false);

        mockMvc.perform(get("/api/v1/payments")
                        .header("X-App-Id", APP_ID).header("X-Tenant-Id", uniqueTenant()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.total").value(0));

        mockMvc.perform(get("/api/v1/payments")
                        .header("X-App-Id", "OTHER-APP").header("X-Tenant-Id", tenant))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.total").value(0));
    }

    @Test
    void rejectsInvalidPaymentStatus() throws Exception {
        mockMvc.perform(get("/api/v1/payments")
                        .header("X-App-Id", APP_ID).header("X-Tenant-Id", uniqueTenant())
                        .param("status", "NOPE"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("T400001"));
    }

    @Test
    void refundPagingFiltersAndDetail() throws Exception {
        String tenant = uniqueTenant();
        String refund1 = insertRefund(tenant, "REF-IT-1", "PAY-R-1", "ORD-R-1", 1_000L);
        insertRefund(tenant, "REF-IT-2", "PAY-R-2", "ORD-R-2", 2_000L);
        insertRefund(tenant, "REF-IT-3", "PAY-R-3", "ORD-R-1", 3_000L);

        mockMvc.perform(get("/api/v1/refunds")
                        .header("X-App-Id", APP_ID).header("X-Tenant-Id", tenant)
                        .param("page", "0").param("size", "2"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.total").value(3))
                .andExpect(jsonPath("$.size").value(2))
                .andExpect(jsonPath("$.items.length()").value(2))
                .andExpect(jsonPath("$.items[0].refundNo").isNotEmpty())
                .andExpect(jsonPath("$.items[0].requestedAt").isNotEmpty());

        // 按 orderNo 模糊：ORD-R-1 有两笔退款
        mockMvc.perform(get("/api/v1/refunds")
                        .header("X-App-Id", APP_ID).header("X-Tenant-Id", tenant)
                        .param("orderNo", "ORD-R-1"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.total").value(2));

        // 按退款单号 + 状态精确筛选
        mockMvc.perform(get("/api/v1/refunds")
                        .header("X-App-Id", APP_ID).header("X-Tenant-Id", tenant)
                        .param("refundNo", "ref-it-1")
                        .param("status", "CREATED"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.total").value(1))
                .andExpect(jsonPath("$.items[0].refundNo").value(refund1));

        // 详情接口必须可用且字段与 RefundView 一致
        mockMvc.perform(get("/api/v1/refunds/{refundNo}", refund1)
                        .header("X-App-Id", APP_ID).header("X-Tenant-Id", tenant))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.refundNo").value(refund1))
                .andExpect(jsonPath("$.orderNo").value("ORD-R-1"))
                .andExpect(jsonPath("$.refundAmount").value(1000))
                .andExpect(jsonPath("$.status").value("CREATED"));

        // 其他租户看不到该退款单
        mockMvc.perform(get("/api/v1/refunds/{refundNo}", refund1)
                        .header("X-App-Id", APP_ID).header("X-Tenant-Id", uniqueTenant()))
                .andExpect(status().isNotFound());
    }

    @Test
    void rejectsInvalidRefundStatus() throws Exception {
        mockMvc.perform(get("/api/v1/refunds")
                        .header("X-App-Id", APP_ID).header("X-Tenant-Id", uniqueTenant())
                        .param("status", "WAITING"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("T400001"));
    }

    private String insertPayment(String tenant, String paymentNo, String orderNo,
                                 String channelCode, long amount, boolean succeeded) {
        PaymentOrder payment = PaymentOrder.create(new CreatePaymentSpec(
                        paymentNo, orderNo, APP_ID, tenant, MERCHANT_ID, channelCode, "JSAPI",
                        Money.of(amount, "CNY"), ClientContext.empty()),
                NOW, "EVT-C-" + paymentNo);
        if (succeeded) {
            payment.markPaying(NOW);
            payment.succeed(Money.of(amount, "CNY"), NOW, NOW, "EVT-S-" + paymentNo);
        }
        paymentOrderRepository.insert(payment);
        return paymentNo;
    }

    private String insertRefund(String tenant, String refundNo, String paymentNo,
                                String orderNo, long amount) {
        RefundOrder refund = RefundOrder.create(new CreateRefundSpec(
                        refundNo, paymentNo, orderNo, APP_ID, tenant, MERCHANT_ID, "MOCK",
                        Money.of(amount, "CNY"), "集成测试退款"),
                NOW);
        refundOrderRepository.insert(refund);
        return refundNo;
    }

    private static String uniqueTenant() {
        return "T" + UUID.randomUUID().toString().replace("-", "").substring(0, 12);
    }
}
