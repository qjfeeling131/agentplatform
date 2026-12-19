package com.acme.trade.order.interfaces.rest;

import com.acme.trade.order.application.OrderApplicationService;
import com.acme.trade.order.application.command.CreateOrderCommand;
import com.acme.trade.shared.context.AppContext;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * 订单后台分页查询 API 集成测试：H2(PostgreSQL 兼容模式) + MockMvc 全栈验证。
 * 每个用例使用独立租户，避免共享内存库中的跨用例数据干扰。
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.MOCK)
@AutoConfigureMockMvc
@ActiveProfiles("test")
class OrderListApiTest {

    private static final String APP_ID = "APP-IT-ORDER";

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private OrderApplicationService orderApplicationService;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Test
    void returnsPagedItemsWithEnvelope() throws Exception {
        String tenant = uniqueTenant();
        createOrder(tenant, "BIZ-PAGE-1", "user-1");
        createOrder(tenant, "BIZ-PAGE-2", "user-2");
        createOrder(tenant, "BIZ-PAGE-3", "user-3");

        mockMvc.perform(get("/api/v1/orders")
                        .header("X-App-Id", APP_ID).header("X-Tenant-Id", tenant)
                        .param("page", "0").param("size", "2"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.page").value(0))
                .andExpect(jsonPath("$.size").value(2))
                .andExpect(jsonPath("$.total").value(3))
                .andExpect(jsonPath("$.items.length()").value(2))
                .andExpect(jsonPath("$.items[0].orderNo").isNotEmpty())
                .andExpect(jsonPath("$.items[0].payableAmount").isNumber())
                .andExpect(jsonPath("$.items[0].refundableAmount").isNumber());

        mockMvc.perform(get("/api/v1/orders")
                        .header("X-App-Id", APP_ID).header("X-Tenant-Id", tenant)
                        .param("page", "1").param("size", "2"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.page").value(1))
                .andExpect(jsonPath("$.total").value(3))
                .andExpect(jsonPath("$.items.length()").value(1));
    }

    @Test
    void filtersByStatusAndFuzzyOrderNo() throws Exception {
        String tenant = uniqueTenant();
        String paidOrderNo = createOrder(tenant, "BIZ-FILTER-PAID", "user-paid");
        String createdOrderNo = createOrder(tenant, "BIZ-FILTER-CREATED", "user-created");
        jdbcTemplate.update("UPDATE order_trade SET status = 'PAID', paid_amount = 10000 WHERE order_no = ?",
                paidOrderNo);

        mockMvc.perform(get("/api/v1/orders")
                        .header("X-App-Id", APP_ID).header("X-Tenant-Id", tenant)
                        .param("status", "PAID"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.total").value(1))
                .andExpect(jsonPath("$.items[0].orderNo").value(paidOrderNo))
                .andExpect(jsonPath("$.items[0].status").value("PAID"));

        // 完整单号转小写后仍能大小写不敏感命中（LIKE %q%）
        String fragment = paidOrderNo.toLowerCase();
        mockMvc.perform(get("/api/v1/orders")
                        .header("X-App-Id", APP_ID).header("X-Tenant-Id", tenant)
                        .param("orderNo", fragment))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.total").value(1))
                .andExpect(jsonPath("$.items[0].orderNo").value(paidOrderNo));

        // 业务单号模糊筛选
        mockMvc.perform(get("/api/v1/orders")
                        .header("X-App-Id", APP_ID).header("X-Tenant-Id", tenant)
                        .param("bizOrderNo", "FILTER-CREATED"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.total").value(1))
                .andExpect(jsonPath("$.items[0].orderNo").value(createdOrderNo));
    }

    @Test
    void clampsSizeAndNormalizesNegativePage() throws Exception {
        String tenant = uniqueTenant();
        createOrder(tenant, "BIZ-CLAMP-1", "u1");
        createOrder(tenant, "BIZ-CLAMP-2", "u2");
        createOrder(tenant, "BIZ-CLAMP-3", "u3");

        mockMvc.perform(get("/api/v1/orders")
                        .header("X-App-Id", APP_ID).header("X-Tenant-Id", tenant)
                        .param("page", "-9").param("size", "0"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.page").value(0))
                .andExpect(jsonPath("$.size").value(1))
                .andExpect(jsonPath("$.items.length()").value(1));

        mockMvc.perform(get("/api/v1/orders")
                        .header("X-App-Id", APP_ID).header("X-Tenant-Id", tenant)
                        .param("size", "999"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.size").value(100))
                .andExpect(jsonPath("$.total").value(3))
                .andExpect(jsonPath("$.items.length()").value(3));
    }

    @Test
    void isolatesOtherTenantAndAppContext() throws Exception {
        String tenantA = uniqueTenant();
        createOrder(tenantA, "BIZ-ISOLATED-1", "user-a");

        mockMvc.perform(get("/api/v1/orders")
                        .header("X-App-Id", APP_ID).header("X-Tenant-Id", uniqueTenant()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.total").value(0))
                .andExpect(jsonPath("$.items.length()").value(0));

        mockMvc.perform(get("/api/v1/orders")
                        .header("X-App-Id", "OTHER-APP").header("X-Tenant-Id", tenantA))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.total").value(0));
    }

    @Test
    void rejectsInvalidStatusWithValidationError() throws Exception {
        String tenant = uniqueTenant();
        mockMvc.perform(get("/api/v1/orders")
                        .header("X-App-Id", APP_ID).header("X-Tenant-Id", tenant)
                        .param("status", "NOT_A_STATUS"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("T400001"));
    }

    @Test
    void rejectsMalformedTimeRange() throws Exception {
        String tenant = uniqueTenant();
        mockMvc.perform(get("/api/v1/orders")
                        .header("X-App-Id", APP_ID).header("X-Tenant-Id", tenant)
                        .param("from", "not-a-time"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("T400001"));
    }

    private String createOrder(String tenant, String bizOrderNo, String externalUserId) {
        CreateOrderCommand command = new CreateOrderCommand(
                "NORMAL", bizOrderNo, externalUserId, "CNY",
                10_000L, 0L, 10_000L,
                List.of(new CreateOrderCommand.Item(
                        "BI-" + bizOrderNo, "测试商品", 1, 10_000L, 10_000L)),
                Instant.now().plusSeconds(3600), "https://example.invalid/hook");
        return orderApplicationService
                .createOrder(new AppContext(APP_ID, tenant, "TRACE-IT"),
                        command, "IDEM-" + UUID.randomUUID())
                .orderNo();
    }

    private static String uniqueTenant() {
        return "T" + UUID.randomUUID().toString().replace("-", "").substring(0, 12);
    }
}
