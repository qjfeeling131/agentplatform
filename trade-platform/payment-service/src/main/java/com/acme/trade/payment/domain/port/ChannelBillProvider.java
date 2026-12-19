package com.acme.trade.payment.domain.port;

import com.acme.trade.shared.context.AppContext;

import java.time.LocalDate;
import java.util.List;
import java.util.Optional;

/**
 * 按应用、租户和账期提供渠道账单；empty 表示无账单能力或凭证不可用。
 */
public interface ChannelBillProvider {

    Optional<List<ChannelBillEntry>> fetchBill(AppContext context, String channelCode, LocalDate bizDate);
}
