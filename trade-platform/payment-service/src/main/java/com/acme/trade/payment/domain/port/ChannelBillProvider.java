package com.acme.trade.payment.domain.port;

import com.acme.trade.shared.context.AppContext;

import java.time.LocalDate;
import java.util.List;
import java.util.Optional;

/**
 * 渠道账单提供者：按应用/租户解析商户凭证并拉取账期内的渠道账单。
 *
 * <p>返回 {@link Optional#empty()} 表示该渠道未提供账单能力或当前凭证不可用，
 * 对账退化为本地流水核对；返回空列表表示渠道明确告知该账期无交易。</p>
 */
public interface ChannelBillProvider {

    Optional<List<ChannelBillEntry>> fetch(AppContext context, String channelCode, LocalDate bizDate);
}
