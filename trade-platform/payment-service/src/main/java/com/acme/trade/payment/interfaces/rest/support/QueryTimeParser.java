package com.acme.trade.payment.interfaces.rest.support;

import com.acme.trade.shared.error.BusinessException;
import com.acme.trade.shared.error.TradeErrorCode;

import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.time.format.DateTimeParseException;

/**
 * 列表查询时间参数解析：接受完整 ISO-8601 Instant（如 2026-12-18T00:00:00Z）
 * 或仅日期 yyyy-MM-dd（按 UTC 解析）。
 *
 * <p>from 的日期取当天起点；to 的日期取次日起点（配合 {@code < to} 过滤即可覆盖全天）。
 * 空白字符串视为未传，返回 {@code null}。</p>
 */
public final class QueryTimeParser {

    private QueryTimeParser() {
    }

    /** 解析 from 参数；仅日期时取当天 00:00 UTC。 */
    public static Instant parseFrom(String value) {
        return parse(value, false);
    }

    /** 解析 to 参数；仅日期时取次日 00:00 UTC（半开区间右端）。 */
    public static Instant parseTo(String value) {
        return parse(value, true);
    }

    private static Instant parse(String value, boolean exclusiveDateEnd) {
        if (value == null || value.isBlank()) {
            return null;
        }
        String text = value.trim();
        try {
            return Instant.parse(text);
        } catch (DateTimeParseException ignored) {
            // 继续尝试纯日期格式
        }
        try {
            LocalDate date = LocalDate.parse(text);
            return exclusiveDateEnd
                    ? date.plusDays(1).atStartOfDay(ZoneOffset.UTC).toInstant()
                    : date.atStartOfDay(ZoneOffset.UTC).toInstant();
        } catch (DateTimeParseException e) {
            throw new BusinessException(TradeErrorCode.VALIDATION_ERROR,
                    "时间参数必须是 ISO-8601 Instant 或 yyyy-MM-dd 格式: " + value);
        }
    }
}
