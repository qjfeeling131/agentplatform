package com.acme.trade.payment;

import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;

/**
 * 应用上下文冒烟测试：验证 Flyway 迁移、渠道配置初始化与 Bean 装配。
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.NONE)
@ActiveProfiles("test")
class PaymentServiceContextTest {

    @Test
    void contextLoads() {
        // 上下文成功启动即视为通过
    }
}
