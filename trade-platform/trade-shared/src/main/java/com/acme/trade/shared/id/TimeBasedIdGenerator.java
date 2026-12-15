package com.acme.trade.shared.id;

import java.time.Instant;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.concurrent.atomic.AtomicLong;

/**
 * 基于 UTC 时间片 + 进程内原子序列的单号生成实现。
 *
 * <p>单号仅由时间与序列构成，不含租户或业务语义，避免泄露业务信息；数据库唯一约束作为最终兜底。</p>
 */
public final class TimeBasedIdGenerator implements IdGenerator {

    private static final DateTimeFormatter FORMATTER =
            DateTimeFormatter.ofPattern("yyyyMMddHHmmssSSS").withZone(ZoneOffset.UTC);
    private static final long SEQUENCE_MODULUS = 10_000L;

    private final AtomicLong sequence = new AtomicLong();

    @Override
    public String next(String prefix) {
        if (prefix == null || prefix.isBlank()) {
            throw new IllegalArgumentException("单号前缀不能为空");
        }
        long seq = Math.floorMod(sequence.incrementAndGet(), SEQUENCE_MODULUS);
        return prefix + FORMATTER.format(Instant.now()) + "%04d".formatted(seq);
    }
}
