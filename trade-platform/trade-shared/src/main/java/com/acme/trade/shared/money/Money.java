package com.acme.trade.shared.money;

import java.util.Locale;
import java.util.Objects;

/**
 * 金额值对象。
 *
 * <p>金额一律使用最小货币单位（如人民币“分”）的 {@code long} 表示，禁止使用 {@code double}/{@code float}，
 * 避免浮点误差导致的交易金额错账。</p>
 */
public record Money(long amount, String currency) implements Comparable<Money> {

    public Money {
        Objects.requireNonNull(currency, "currency 不能为空");
        String normalized = currency.trim().toUpperCase(Locale.ROOT);
        if (normalized.length() != 3) {
            throw new IllegalArgumentException("currency 必须是 ISO-4217 三位字母币种代码，实际为: " + currency);
        }
        currency = normalized;
        if (amount < 0) {
            throw new IllegalArgumentException("金额不能为负数: " + amount);
        }
    }

    public static Money of(long amount, String currency) {
        return new Money(amount, currency);
    }

    public static Money zero(String currency) {
        return new Money(0L, currency);
    }

    public Money plus(Money other) {
        requireSameCurrency(other);
        return new Money(Math.addExact(amount, other.amount), currency);
    }

    /**
     * 扣减金额，结果不允许为负数。
     */
    public Money minus(Money other) {
        requireSameCurrency(other);
        long result = Math.subtractExact(amount, other.amount);
        if (result < 0) {
            throw new IllegalArgumentException("金额扣减后为负数: %d - %d".formatted(amount, other.amount));
        }
        return new Money(result, currency);
    }

    public boolean isZero() {
        return amount == 0L;
    }

    public boolean isPositive() {
        return amount > 0L;
    }

    public boolean isGreaterThan(Money other) {
        requireSameCurrency(other);
        return amount > other.amount;
    }

    public boolean isLessThan(Money other) {
        requireSameCurrency(other);
        return amount < other.amount;
    }

    public boolean isSameAmount(Money other) {
        return other != null && amount == other.amount;
    }

    private void requireSameCurrency(Money other) {
        Objects.requireNonNull(other, "other 不能为空");
        if (!currency.equals(other.currency)) {
            throw new IllegalArgumentException("币种不一致: %s vs %s".formatted(currency, other.currency));
        }
    }

    @Override
    public int compareTo(Money other) {
        requireSameCurrency(other);
        return Long.compare(amount, other.amount);
    }

    @Override
    public String toString() {
        return amount + " " + currency;
    }
}
