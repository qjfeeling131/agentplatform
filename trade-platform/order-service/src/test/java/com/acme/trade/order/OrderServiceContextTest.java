package com.acme.trade.order;

import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;

/**
 * 应用上下文冒烟测试：验证 Flyway 迁移脚本、Bean 装配与 H2(PostgreSQL 兼容模式) 下的 DDL 兼容性。
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.NONE)
@ActiveProfiles("test")
class OrderServiceContextTest {

    @Test
    void contextLoads() {
        // 上下文成功启动即视为通过
    }
}
