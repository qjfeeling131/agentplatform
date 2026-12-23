package com.acme.trade.event.metrics;

import com.acme.trade.event.config.EventBusProperties;
import com.acme.trade.event.store.EventBusJdbcStore;
import io.micrometer.core.instrument.Gauge;
import io.micrometer.core.instrument.MeterRegistry;
import org.springframework.jdbc.core.JdbcTemplate;

import java.sql.Timestamp;
import java.time.Duration;
import java.time.Instant;
import java.util.regex.Pattern;

/**
 * V1.1 §9 交易事件总线指标：
 * trade_outbox_pending / trade_outbox_oldest_age_seconds / trade_outbox_dead_total /
 * trade_inbox_failed / trade_event_retry_pending / trade_dlq_size。
 *
 * <p>MeterRegistry 为可选依赖（micrometer-core optional）；表名来自配置且经白名单字符校验，
 * 避免拼接 SQL 注入。任一指标查询失败均回退 0，不影响业务。</p>
 */
public class TradeEventMetrics {

    private static final Pattern SAFE_TABLE = Pattern.compile("^[a-z][a-z0-9_]{0,63}$");

    private final MeterRegistry registry;
    private final EventBusJdbcStore eventBusStore;
    private final JdbcTemplate jdbcTemplate;
    private final EventBusProperties properties;

    public TradeEventMetrics(MeterRegistry registry,
                             EventBusJdbcStore eventBusStore,
                             JdbcTemplate jdbcTemplate,
                             EventBusProperties properties) {
        this.registry = registry;
        this.eventBusStore = eventBusStore;
        this.jdbcTemplate = jdbcTemplate;
        this.properties = properties;
        bind();
    }

    private void bind() {
        if (registry == null) {
            return;
        }
        Gauge.builder("trade_inbox_failed", this, m -> safe(this::countInboxFailed))
                .description("Inbox 中 FAILED 状态事件数").register(registry);
        Gauge.builder("trade_event_retry_pending", eventBusStore, s -> safe(() -> s.countRetryByStatus("PENDING")))
                .description("event_retry 待重试事件数").register(registry);
        Gauge.builder("trade_dlq_size", eventBusStore, s -> safe(() -> s.countDeadLetters("DEAD")))
                .description("应用层事件死信未处理数").register(registry);

        String outboxTable = properties.getOutboxTable();
        if (outboxTable != null && SAFE_TABLE.matcher(outboxTable).matches()) {
            Gauge.builder("trade_outbox_pending", this, m -> m.countOutboxStatus(outboxTable, "PENDING"))
                    .description("Outbox 待派发事件数").register(registry);
            Gauge.builder("trade_outbox_dead_total", this, m -> m.countOutboxStatus(outboxTable, "DEAD"))
                    .description("Outbox 死信事件总数").register(registry);
            Gauge.builder("trade_outbox_oldest_age_seconds", this, m -> m.oldestOutboxAgeSeconds(outboxTable))
                    .description("Outbox 最老待派发事件滞留秒数").register(registry);
        }
    }

    private double countInboxFailed() {
        return eventBusStore.countInboxByStatus("FAILED");
    }

    private double countOutboxStatus(String table, String status) {
        return safe(() -> {
            Long value = jdbcTemplate.queryForObject(
                    "SELECT COUNT(1) FROM " + table + " WHERE status = ?", Long.class, status);
            return value == null ? 0L : value;
        });
    }

    private double oldestOutboxAgeSeconds(String table) {
        return safe(() -> {
            Timestamp oldest = jdbcTemplate.queryForObject(
                    "SELECT MIN(created_at) FROM " + table + " WHERE status = 'PENDING'",
                    Timestamp.class);
            if (oldest == null) {
                return 0L;
            }
            return Duration.between(oldest.toInstant(), Instant.now()).getSeconds();
        });
    }

    private interface MetricSupplier {
        double get() throws Exception;
    }

    private static double safe(MetricSupplier supplier) {
        try {
            return supplier.get();
        } catch (Exception e) {
            return 0.0;
        }
    }
}
