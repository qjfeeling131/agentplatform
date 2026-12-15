package com.acme.trade.order.infrastructure.persistence;

import com.acme.trade.shared.event.EventConsumptionStore;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import java.time.Instant;

/**
 * 订单侧事件消费登记：唯一约束 (consumer_name, event_id) 保证同一事件只被处理一次。
 */
@Repository
public class JdbcEventConsumptionStore implements EventConsumptionStore {

    private static final String INSERT_ONE = """
            INSERT INTO order_event_consumer (consumer_name, event_id, consumed_at) VALUES (?, ?, ?)
            """;

    private final JdbcTemplate jdbcTemplate;

    public JdbcEventConsumptionStore(JdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = jdbcTemplate;
    }

    @Override
    public boolean markConsumedIfAbsent(String consumerName, String eventId, Instant consumedAt) {
        try {
            jdbcTemplate.update(INSERT_ONE, consumerName, eventId, JdbcTimes.toTimestamp(consumedAt));
            return true;
        } catch (DuplicateKeyException e) {
            return false;
        }
    }
}
