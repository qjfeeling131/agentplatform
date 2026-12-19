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
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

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
        register("app-duplicate", "ACTIVE");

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
        register("app-bind", "ACTIVE");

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
        register("app-unbind", "ACTIVE");
        bind("app-unbind", "tenant-1");

        mockMvc.perform(post("/internal/v1/apps/app-unbind/tenants/tenant-1/unbind")
                        .header("X-Internal-Secret", SECRET))
                .andExpect(status().isNoContent());
        mockMvc.perform(post("/internal/v1/apps/app-unbind/tenants/tenant-1/unbind")
                        .header("X-Internal-Secret", SECRET))
                .andExpect(status().isNoContent());

        mockMvc.perform(get("/internal/v1/apps/app-unbind/tenants/tenant-1/access")
                        .header("X-Internal-Secret", SECRET))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.bizCode").value("APP_ACCESS_DENIED"));
    }

    @Test
    void rejectsMissingOrIncorrectInternalSecret() throws Exception {
        String request = json(Map.of("appId", "app-secret", "appName", "密钥测试", "appType", "WEB"));

        mockMvc.perform(post("/internal/v1/apps")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(request))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.bizCode").value("FORBIDDEN"));

        mockMvc.perform(post("/internal/v1/apps")
                        .header("X-Internal-Secret", "incorrect")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(request))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.bizCode").value("FORBIDDEN"));
    }

    @Test
    void returnsActiveAccessForActiveAppAndBinding() throws Exception {
        register("app-access", "ACTIVE");
        bind("app-access", "tenant-1");

        mockMvc.perform(get("/internal/v1/apps/app-access/tenants/tenant-1/access")
                        .header("X-Internal-Secret", SECRET))
                .andExpect(status().isOk())
                .andExpect(content().json("""
                        {"appId":"app-access","tenantId":"tenant-1","status":"ACTIVE"}
                        """));
    }

    @Test
    void deniesAccessWithDistinctNotFoundCodes() throws Exception {
        mockMvc.perform(get("/internal/v1/apps/missing/tenants/tenant-1/access")
                        .header("X-Internal-Secret", SECRET))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.bizCode").value("APP_NOT_FOUND"));

        register("app-no-binding", "ACTIVE");
        mockMvc.perform(get("/internal/v1/apps/app-no-binding/tenants/tenant-1/access")
                        .header("X-Internal-Secret", SECRET))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.bizCode").value("APP_BINDING_NOT_FOUND"));
    }

    @Test
    void deniesAccessForDisabledApplication() throws Exception {
        register("app-disabled", "DISABLED");
        bind("app-disabled", "tenant-1");

        mockMvc.perform(get("/internal/v1/apps/app-disabled/tenants/tenant-1/access")
                        .header("X-Internal-Secret", SECRET))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.bizCode").value("APP_ACCESS_DENIED"));
    }

    private void register(String appId, String appStatus) throws Exception {
        mockMvc.perform(post("/internal/v1/apps")
                        .header("X-Internal-Secret", SECRET)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of(
                                "appId", appId,
                                "appName", "测试应用",
                                "appType", "WEB",
                                "status", appStatus))))
                .andExpect(status().isCreated());
    }

    private void bind(String appId, String tenantId) throws Exception {
        mockMvc.perform(post("/internal/v1/apps/{appId}/tenants", appId)
                        .header("X-Internal-Secret", SECRET)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of("tenantId", tenantId))))
                .andExpect(status().isOk());
    }

    private String json(Map<String, String> body) throws Exception {
        return objectMapper.writeValueAsString(body);
    }
}
