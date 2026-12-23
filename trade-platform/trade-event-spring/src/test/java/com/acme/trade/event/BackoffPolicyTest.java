package com.acme.trade.event;

import com.acme.trade.event.backoff.BackoffPolicy;
import org.junit.jupiter.api.Test;

import java.util.Random;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 指数退避 + 抖动区间与上限。
 */
class BackoffPolicyTest {

    @Test
    void shouldProduceExponentialSequenceWithoutJitter() {
        BackoffPolicy policy = new BackoffPolicy(1000, 2.0, 60_000, 0.0, new Random(1));
        assertEquals(1000, policy.delayMillis(1));
        assertEquals(2000, policy.delayMillis(2));
        assertEquals(4000, policy.delayMillis(3));
        assertEquals(8000, policy.delayMillis(4));
        assertEquals(16000, policy.delayMillis(5));
        assertEquals(32000, policy.delayMillis(6));
        assertEquals(60_000, policy.delayMillis(7));
        assertEquals(60_000, policy.delayMillis(20));
    }

    @Test
    void shouldStayWithinJitterBandAndCap() {
        // 固定种子，多次取样仍必须落在 ±20% 区间且不超过上限
        BackoffPolicy policy = new BackoffPolicy(1000, 2.0, 60_000, 0.2, new Random(42));
        for (int i = 0; i < 200; i++) {
            long d1 = policy.delayMillis(1);
            assertTrue(d1 >= 800 && d1 <= 1200, "first delay out of band: " + d1);
            long capped = policy.delayMillis(50);
            assertTrue(capped >= 0 && capped <= 60_000, "delay exceeded cap: " + capped);
        }
    }
}
