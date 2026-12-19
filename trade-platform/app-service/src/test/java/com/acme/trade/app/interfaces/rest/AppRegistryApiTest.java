package com.acme.trade.app.interfaces.rest;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;

import java.util.UUID;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * 接入应用登记接口测试：注册、重复注册、租户绑定/解绑、内部鉴权与不存在场景。
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.MOCK)
@AutoConfigureMockMvc
@ActiveProfiles("test")
class AppRegistryApiTest {

    private static final String SECRET = "test-internal-secret";

    @Autowired
    private MockMvc mockMvc;

    @Test
    void registerThenBindAndUnbindTenant() throws Exception {
        String appId = "app-" + UUID.randomUUID().toString().substring(0, 8);
        String tenantId = "tenant-" + UUID.randomUUID().toString().substring(0, 8);
        String body = "{\"appId\":\"" + appId + "\",\"appName\":\"小程序商城\",\"contact\":\"ops@acme.test\"}";

        mockMvc.perform(post("/internal/v1/apps").header("X-Internal-Secret", SECRET)
                        .contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.appId").value(appId))
                .andExpect(jsonPath("$.status").value("ACTIVE"))
                .andExpect(jsonPath("$.appType").value("BUSINESS"));

        mockMvc.perform(post("/internal/v1/apps").header("X-Internal-Secret", SECRET)
                        .contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("T409501"));

        mockMvc.perform(get("/internal/v1/apps/{appId}", appId).header("X-Internal-Secret", SECRET))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.appName").value("小程序商城"));

        mockMvc.perform(post("/internal/v1/apps/{appId}/tenants", appId)
                        .header("X-Internal-Secret", SECRET)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"tenantId\":\"" + tenantId + "\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.tenantId").value(tenantId))
                .andExpect(jsonPath("$.status").value("ACTIVE"));

        // 重复绑定按幂等处理，仍返回 ACTIVE。
        mockMvc.perform(post("/internal/v1/apps/{appId}/tenants", appId)
                        .header("X-Internal-Secret", SECRET)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"tenantId\":\"" + tenantId + "\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("ACTIVE"));

        mockMvc.perform(get("/internal/v1/apps/{appId}/tenants", appId)
                        .header("X-Internal-Secret", SECRET))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].tenantId").value(tenantId));

        mockMvc.perform(post("/internal/v1/apps/{appId}/tenants/{tenantId}/unbind", appId, tenantId)
                        .header("X-Internal-Secret", SECRET))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("INACTIVE"));

        mockMvc.perform(post("/internal/v1/apps/{appId}/tenants/{tenantId}/unbind", appId,
                        "tenant-not-bound")
                        .header("X-Internal-Secret", SECRET))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("T404502"));
    }

    @Test
    void rejectsMissingSecretAndUnknownApp() throws Exception {
        mockMvc.perform(get("/internal/v1/apps/any-app"))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("T403001"));

        mockMvc.perform(get("/internal/v1/apps/app-missing").header("X-Internal-Secret", SECRET))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("T404501"));
    }
}
