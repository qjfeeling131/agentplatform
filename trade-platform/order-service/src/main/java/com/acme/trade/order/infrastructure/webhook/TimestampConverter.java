package com.acme.trade.order.infrastructure.webhook;

import java.sql.Timestamp;
import java.time.Instant;

/**
 * Webhook 存储层时间转换工具。
 */
final class TimestampConverter {

    private TimestampConverter() {
    }

    static Timestamp toTimestamp(Instant instant) {
        return instant == null ? null : Timestamp.from(instant);
    }
}
