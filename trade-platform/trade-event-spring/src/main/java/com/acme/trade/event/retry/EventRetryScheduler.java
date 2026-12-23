package com.acme.trade.event.retry;

import com.acme.trade.event.backoff.BackoffPolicy;
import com.acme.trade.event.config.EventBusProperties;
import com.acme.trade.event.publish.EventBusPublisher;
import com.acme.trade.event.store.EventBusJdbcStore;
import com.acme.trade.event.store.RetryRow;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.scheduling.annotation.Scheduled;

import java.time.Instant;
import java.util.List;

/**
 * 到期 event_retry 重投调度器（V1.1 §5.3）。
 *
 * <p>仅当容器中存在 {@link EventBusPublisher}（RabbitMQ 模式）时真正发布；
 * 重投沿用原 event_id 与原 exchange/routing-key，消费侧 Inbox 唯一保证不产生重复业务效果。
 * 调度开关与间隔由 {@code trade.events.retry.*} 控制，测试环境可关闭。</p>
 */
public class EventRetryScheduler {

    private static final Logger log = LoggerFactory.getLogger(EventRetryScheduler.class);

    private final EventBusJdbcStore store;
    private final ObjectProvider<EventBusPublisher> publisherProvider;
    private final BackoffPolicy backoffPolicy;
    private final EventBusProperties properties;

    public EventRetryScheduler(EventBusJdbcStore store,
                               ObjectProvider<EventBusPublisher> publisherProvider,
                               BackoffPolicy backoffPolicy,
                               EventBusProperties properties) {
        this.store = store;
        this.publisherProvider = publisherProvider;
        this.backoffPolicy = backoffPolicy;
        this.properties = properties;
    }

    @Scheduled(fixedDelayString = "${trade.events.retry.scheduler-interval-ms:5000}")
    public void dispatchDueRetries() {
        if (!properties.getRetry().isSchedulerEnabled()) {
            return;
        }
        EventBusPublisher publisher = publisherProvider.getIfAvailable();
        if (publisher == null) {
            // HTTP 传输模式下由来源服务的 Outbox/Relay 重投，本调度器空转
            return;
        }
        Instant now = Instant.now();
        List<RetryRow> due = store.findDueRetries(properties.getRetry().getBatchSize(), now);
        for (RetryRow row : due) {
            try {
                publisher.publish(row.exchangeName(), row.routingKey(), row.envelopePayload());
                store.markRetryDispatched(row.id(), Instant.now());
                log.info("重试事件已重新发布 retryId={} eventId={} attempt={}",
                        row.id(), row.eventId(), row.attempts());
            } catch (Exception e) {
                int nextAttempt = row.attempts() + 1;
                long delayMs = backoffPolicy.delayMillis(nextAttempt);
                store.bumpRetrySchedule(row.id(), Instant.now().plusMillis(delayMs),
                        e.getMessage(), Instant.now());
                log.warn("重试事件发布失败，顺延 {}ms retryId={} eventId={}",
                        delayMs, row.id(), row.eventId(), e);
            }
        }
    }
}
