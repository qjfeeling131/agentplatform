package com.acme.trade.app.infrastructure.config;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.time.Clock;

/**
 * 应用服务基础 Bean。
 */
@Configuration
public class AppServiceConfiguration {

    @Bean
    public Clock clock() {
        return Clock.systemUTC();
    }
}
