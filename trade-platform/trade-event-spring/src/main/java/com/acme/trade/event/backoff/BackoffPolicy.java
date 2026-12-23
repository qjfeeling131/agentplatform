package com.acme.trade.event.backoff;

import java.util.Random;

/**
 * 指数退避 + 全抖动策略（V1.1 §5.3）。
 *
 * <p>第 n 次失败（n 从 1 开始）的基础延迟为
 * {@code min(maxDelay, initialDelay * multiplier^(n-1))}，
 * 再施加 ±jitterRatio 的均匀抖动。注入固定种子的 {@link Random} 即可在测试中得到确定序列。</p>
 */
public final class BackoffPolicy {

    private final long initialDelayMs;
    private final double multiplier;
    private final long maxDelayMs;
    private final double jitterRatio;
    private final Random random;

    public BackoffPolicy(long initialDelayMs, double multiplier, long maxDelayMs,
                         double jitterRatio, Random random) {
        if (initialDelayMs < 0) {
            throw new IllegalArgumentException("initialDelayMs 不能为负");
        }
        if (multiplier < 1.0) {
            throw new IllegalArgumentException("multiplier 不能小于 1");
        }
        if (maxDelayMs < initialDelayMs) {
            throw new IllegalArgumentException("maxDelayMs 不能小于 initialDelayMs");
        }
        if (jitterRatio < 0 || jitterRatio > 1) {
            throw new IllegalArgumentException("jitterRatio 必须在 [0,1]");
        }
        this.initialDelayMs = initialDelayMs;
        this.multiplier = multiplier;
        this.maxDelayMs = maxDelayMs;
        this.jitterRatio = jitterRatio;
        this.random = random == null ? new Random() : random;
    }

    /**
     * @param failureAttempt 已发生的失败次数（1 表示第一次失败后的重试延迟）
     * @return 距离下次重试的毫秒数（始终 >= 0）
     */
    public long delayMillis(int failureAttempt) {
        int attempt = Math.max(1, failureAttempt);
        double base = initialDelayMs * Math.pow(multiplier, attempt - 1.0);
        long capped = base >= maxDelayMs ? maxDelayMs : (long) base;
        if (jitterRatio == 0.0) {
            return capped;
        }
        double factor = 1.0 + (random.nextDouble() * 2.0 - 1.0) * jitterRatio;
        long jittered = (long) Math.round(capped * factor);
        return Math.max(0L, Math.min(maxDelayMs, jittered));
    }

    public long getInitialDelayMs() {
        return initialDelayMs;
    }

    public long getMaxDelayMs() {
        return maxDelayMs;
    }
}
