package com.acme.trade.payment;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 应用上下文冒烟测试：验证 Flyway 迁移、渠道配置初始化与 Bean 装配。
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.NONE)
@ActiveProfiles("test")
class PaymentServiceContextTest {

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Test
    void contextLoads() {
        // 上下文成功启动即视为通过
    }

    @Test
    void wechatStubChannelStaysDisabledWithoutMerchantBinding() {
        Boolean wechatEnabled = jdbcTemplate.queryForObject(
                "SELECT enabled FROM payment_channel WHERE channel_code = 'WECHAT_PAY'", Boolean.class);
        assertThat(wechatEnabled).isFalse();

        Boolean mockEnabled = jdbcTemplate.queryForObject(
                "SELECT enabled FROM payment_channel WHERE channel_code = 'MOCK'", Boolean.class);
        assertThat(mockEnabled).isTrue();

        Integer bindings = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM merchant_channel_binding WHERE channel_code = 'WECHAT_PAY'", Integer.class);
        assertThat(bindings).isZero();
    }
}
