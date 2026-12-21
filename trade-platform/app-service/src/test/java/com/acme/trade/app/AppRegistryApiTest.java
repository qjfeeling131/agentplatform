package com.acme.trade.app;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;

import java.util.Map;

import static org.hamcrest.Matchers.hasSize;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * 应用登记、租户绑定与访问判定接口测试。
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class AppRegistryApiTest {

    private static final String SECRET = "test-internal-secret";

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @BeforeEach
    void cleanDatabase() {
        jdbcTemplate.update("DELETE FROM app_tenant_binding");
        jdbcTemplate.update("DELETE FROM app_registry");
    }

    @Test
    void registersAndQueriesAnApplication() throws Exception {
        mockMvc.perform(post("/internal/v1/apps")
                        .header("X-Internal-Secret", SECRET)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of(
                                "appId", "app-register",
                                "appName", "登记应用",
                                "appType", "WEB",
                                "contact", "owner@example.com"))))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.appId").value("app-register"))
                .andExpect(jsonPath("$.status").value("ACTIVE"))
                .andExpect(jsonPath("$.createdAt").exists());

        mockMvc.perform(get("/internal/v1/apps/app-register")
                        .header("X-Internal-Secret", SECRET))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.appName").value("登记应用"))
                .andExpect(jsonPath("$.contact").value("owner@example.com"));
    }

    @Test
    void rejectsDuplicateRegistrationWithConflict() throws Exception {
        register("app-duplicate");

        mockMvc.perform(post("/internal/v1/apps")
                        .header("X-Internal-Secret", SECRET)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of(
                                "appId", "app-duplicate",
                                "appName", "重复应用",
                                "appType", "WEB"))))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.bizCode").value("APP_EXISTS"));
    }

    @Test
    void bindingIsIdempotentAndListedOnlyOnce() throws Exception {
        register("app-bind");

        for (int i = 0; i < 2; i++) {
            mockMvc.perform(post("/internal/v1/apps/app-bind/tenants")
                            .header("X-Internal-Secret", SECRET)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(json(Map.of("tenantId", "tenant-1"))))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.status").value("ACTIVE"));
        }

        mockMvc.perform(get("/internal/v1/apps/app-bind/tenants")
                        .header("X-Internal-Secret", SECRET))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$", hasSize(1)))
                .andExpect(jsonPath("$[0].tenantId").value("tenant-1"));
    }

    @Test
    void unbindIsIdempotentAndRevokesAccess() throws Exception {
        register("app-unbind");
        bind("app-unbind", "tenant-1");

        mockMvc.perform(get("/internal/v1/apps/app-unbind/tenants/tenant-1/access")
                        .header("X-Internal-Secret", SECRET))
                .andExpect(status().isNoContent());

        for (int i = 0; i < 2; i++) {
            mockMvc.perform(post("/internal/v1/apps/app-unbind/tenants/tenant-1/unbind")
                            .header("X-Internal-Secret", SECRET))
                    .andExpect(status().isNoContent());
        }

        mockMvc.perform(get("/internal/v1/apps/app-unbind/tenants/tenant-1/access")
                        .header("X-Internal-Secret", SECRET))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.bizCode").value("APP_ACCESS_DENIED"));
    }

    @Test
    void deniesAccessForUnboundTenant() throws Exception {
        register("app-unbound");

        mockMvc.perform(get("/internal/v1/apps/app-unbound/tenants/tenant-x/access")
                        .header("X-Internal-Secret", SECRET))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.bizCode").value("APP_ACCESS_DENIED"));
    }

    @Test
    void deniesAccessForDisabledApplication() throws Exception {
        register("app-disabled");
        bind("app-disabled", "tenant-1");
        jdbcTemplate.update("UPDATE app_registry SET status = 'DISABLED' WHERE app_id = 'app-disabled'");

        mockMvc.perform(get("/internal/v1/apps/app-disabled/tenants/tenant-1/access")
                        .header("X-Internal-Secret", SECRET))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.bizCode").value("APP_ACCESS_DENIED"));
    }

    @Test
    void unknownApplicationReturnsNotFoundButAccessCheckIsUniformlyForbidden() throws Exception {
        mockMvc.perform(get("/internal/v1/apps/app-missing")
                        .header("X-Internal-Secret", SECRET))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.bizCode").value("APP_NOT_FOUND"));

        mockMvc.perform(post("/internal/v1/apps/app-missing/tenants")
                        .header("X-Internal-Secret", SECRET)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of("tenantId", "tenant-1"))))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.bizCode").value("APP_NOT_FOUND"));

        // 访问判定不暴露资源存在性差异，统一 403。
        mockMvc.perform(get("/internal/v1/apps/app-missing/tenants/tenant-1/access")
                        .header("X-Internal-Secret", SECRET))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.bizCode").value("APP_ACCESS_DENIED"));
    }

    @Test
    void rejectsInternalCallWithoutSecret() throws Exception {
        mockMvc.perform(get("/internal/v1/apps/any-app"))
                .andExpect(status().isUnauthorized());

        mockMvc.perform(get("/internal/v1/apps/any-app")
                        .header("X-Internal-Secret", "wrong-secret"))
                .andExpect(status().isUnauthorized());
    }

    private void register(String appId) throws Exception {
        mockMvc.perform(post("/internal/v1/apps")
                        .header("X-Internal-Secret", SECRET)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of(
                                "appId", appId,
                                "appName", "应用-" + appId,
                                "appType", "CONSOLE"))))
                .andExpect(status().isCreated());
    }

    private void bind(String appId, String tenantId) throws Exception {
        mockMvc.perform(post("/internal/v1/apps/" + appId + "/tenants")
                        .header("X-Internal-Secret", SECRET)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of("tenantId", tenantId))))
                .andExpect(status().isOk());
    }

    private String json(Map<String, ?> body) throws Exception {
        return objectMapper.writeValueAsString(body);
    }
}
