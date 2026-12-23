package com.acme.trade.event.config;

import com.acme.trade.event.backoff.BackoffPolicy;
import com.acme.trade.event.consume.EventConsumptionTemplate;
import com.acme.trade.event.dlq.DeadLetterReplayService;
import com.acme.trade.event.envelope.EnvelopeCodec;
import com.acme.trade.event.metrics.TradeEventMetrics;
import com.acme.trade.event.publish.EventBusPublisher;
import com.acme.trade.event.publish.RabbitEventBusPublisher;
import com.acme.trade.event.retry.EventRetryScheduler;
import com.acme.trade.event.store.EventBusJdbcStore;
import com.acme.trade.event.topology.RabbitTopologyConfiguration;
import com.acme.trade.event.web.TraceIdFilter;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.micrometer.core.instrument.MeterRegistry;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnExpression;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.PlatformTransactionManager;

import java.util.Random;

/**
 * trade-event-spring 自动装配。
 *
 * <p>通用构件（Codec/Backoff/Inbox-Retry-DLQ 存储/消费模板/指标/TraceId/重试调度）默认装配，
 * 但不依赖外部 Broker；RabbitMQ 拓扑与同步确认发布器仅在
 * {@code trade.events.mq.enabled=true} 且 {@code trade.events.transport=rabbitmq} 时装配。</p>
 */
@AutoConfiguration
@EnableConfigurationProperties(EventBusProperties.class)
public class TradeEventAutoConfiguration {

    @Bean
    @ConditionalOnMissingBean
    public EnvelopeCodec eventEnvelopeCodec(ObjectProvider<ObjectMapper> objectMapper) {
        return new EnvelopeCodec(objectMapper.getIfAvailable());
    }

    @Bean
    @ConditionalOnMissingBean
    public BackoffPolicy eventBackoffPolicy(EventBusProperties properties) {
        EventBusProperties.Retry r = properties.getRetry();
        return new BackoffPolicy(r.getInitialDelayMs(), r.getMultiplier(), r.getMaxDelayMs(),
                r.getJitterRatio(), new Random());
    }

    @Bean
    @ConditionalOnMissingBean
    public EventBusJdbcStore eventBusJdbcStore(JdbcTemplate jdbcTemplate) {
        return new EventBusJdbcStore(jdbcTemplate);
    }

    @Bean
    @ConditionalOnMissingBean
    public EventConsumptionTemplate eventConsumptionTemplate(
            PlatformTransactionManager transactionManager,
            EventBusJdbcStore eventBusJdbcStore,
            BackoffPolicy eventBackoffPolicy,
            EventBusProperties properties,
            EnvelopeCodec eventEnvelopeCodec) {
        return new EventConsumptionTemplate(transactionManager, eventBusJdbcStore,
                eventBackoffPolicy, properties, eventEnvelopeCodec);
    }

    @Bean
    // 服务已存在自有 TraceIdFilter（@Component bean 名通常为 traceIdFilter）时退让，避免双重过滤器
    @ConditionalOnMissingBean(name = "traceIdFilter")
    public TraceIdFilter tradeTraceIdFilter() {
        return new TraceIdFilter();
    }

    @Bean
    @ConditionalOnMissingBean
    public TradeEventMetrics tradeEventMetrics(ObjectProvider<MeterRegistry> meterRegistry,
                                               EventBusJdbcStore eventBusJdbcStore,
                                               JdbcTemplate jdbcTemplate,
                                               EventBusProperties properties) {
        return new TradeEventMetrics(meterRegistry.getIfAvailable(), eventBusJdbcStore,
                jdbcTemplate, properties);
    }

    @Bean
    @ConditionalOnMissingBean
    public EventRetryScheduler eventRetryScheduler(EventBusJdbcStore eventBusJdbcStore,
                                                   ObjectProvider<EventBusPublisher> publisherProvider,
                                                   BackoffPolicy eventBackoffPolicy,
                                                   EventBusProperties properties) {
        return new EventRetryScheduler(eventBusJdbcStore, publisherProvider,
                eventBackoffPolicy, properties);
    }

    @Bean
    @ConditionalOnMissingBean
    public DeadLetterReplayService deadLetterReplayService(
            EventBusJdbcStore eventBusJdbcStore,
            ObjectProvider<EventBusPublisher> publisherProvider) {
        return new DeadLetterReplayService(eventBusJdbcStore, publisherProvider.getIfAvailable());
    }

    /**
     * RabbitMQ 专用装配：拓扑声明 + 同步确认发布器。
     * 各服务自己的 Listener 容器因 Handler 不同，留在服务内按相同条件装配。
     */
    @Configuration(proxyBeanMethods = false)
    @ConditionalOnExpression("${trade.events.mq.enabled:false} and '${trade.events.transport:http}' == 'rabbitmq'")
    @Import(RabbitTopologyConfiguration.class)
    public static class RabbitBusAutoConfiguration {

        @Bean
        @ConditionalOnMissingBean(EventBusPublisher.class)
        public EventBusPublisher rabbitEventBusPublisher(
                org.springframework.amqp.rabbit.connection.ConnectionFactory connectionFactory) {
            return new RabbitEventBusPublisher(connectionFactory);
        }
    }
}
