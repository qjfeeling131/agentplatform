package com.acme.trade.payment.domain.port;

import java.time.LocalDate;

/**
 * 渠道交易账单查询条件。
 */
public record ChannelBillQuery(String channelCode, LocalDate bizDate) {
}
