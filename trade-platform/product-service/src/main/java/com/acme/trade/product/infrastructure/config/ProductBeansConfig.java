package com.acme.trade.product.infrastructure.config;

import com.acme.trade.shared.id.IdGenerator;
import com.acme.trade.shared.id.TimeBasedIdGenerator;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.time.Clock;

/**
 * 商品中心基础设施装配：Clock / IdGenerator。
 *
 * <p>JdbcTemplate、ObjectMapper、事务管理均由 Spring Boot 自动装配；
 * 幂等/Outbox 存储由 {@code @Repository} 扫描装配。</p>
 */
@Configuration
public class ProductBeansConfig {

    @Bean
    public Clock clock() {
        return Clock.systemUTC();
    }

    @Bean
    public IdGenerator idGenerator() {
        return new TimeBasedIdGenerator();
    }
}
