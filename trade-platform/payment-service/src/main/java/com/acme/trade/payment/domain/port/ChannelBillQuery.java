package com.acme.trade.payment.domain.port;

/**
 * 渠道账单查询条件。
 *
 * @param channelCode 渠道编码，如 ALIPAY
 * @param bizDate     账期，格式 yyyy-MM-dd
 */
public record ChannelBillQuery(String channelCode, String bizDate) {
}
