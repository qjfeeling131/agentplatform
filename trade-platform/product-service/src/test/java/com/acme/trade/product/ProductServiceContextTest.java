package com.acme.trade.product;

import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;

/**
 * 商品中心上下文冒烟：验证 Flyway 19 张表迁移、Bean 装配与 H2(PostgreSQL 兼容模式) DDL 兼容性。
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.NONE)
@ActiveProfiles("test")
class ProductServiceContextTest {

    @Test
    void contextLoads() {
        // 上下文成功启动即视为通过
    }
}
