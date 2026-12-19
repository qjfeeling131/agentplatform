package com.acme.trade.payment;

import com.acme.trade.payment.domain.port.PaymentChannelPort;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 应用上下文冒烟测试：验证 Flyway 迁移、渠道配置初始化与 Bean 装配。
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.NONE)
@ActiveProfiles("test")
class PaymentServiceContextTest {

    @Autowired
    private List<PaymentChannelPort> channels;

    @Test
    void contextLoadsWithoutWechatChannel() {
        assertThat(channels).extracting(PaymentChannelPort::channelCode)
                .contains("MOCK", "ALIPAY")
                .doesNotContain("WECHAT_PAY");
    }
}
