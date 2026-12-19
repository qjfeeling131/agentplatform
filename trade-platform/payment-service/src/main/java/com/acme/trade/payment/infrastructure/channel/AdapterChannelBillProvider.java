package com.acme.trade.payment.infrastructure.channel;

import com.acme.trade.payment.domain.port.ChannelBillEntry;
import com.acme.trade.payment.domain.port.ChannelBillProvider;
import com.acme.trade.payment.domain.port.ChannelBillQuery;
import com.acme.trade.payment.domain.port.MerchantRoute;
import com.acme.trade.payment.domain.port.MerchantRouteResolver;
import com.acme.trade.payment.domain.port.PaymentChannelPort;
import com.acme.trade.shared.context.AppContext;
import com.acme.trade.shared.error.SystemException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * 按应用/租户解析商户凭证后，从对应渠道适配器拉取归一化账单。
 *
 * <p>渠道未接入账单能力、或商户凭证缺失时返回 {@link Optional#empty()}，
 * 对账退化为本地流水核对并在日志中留痕，避免因单一渠道账单不可用阻塞整批对账。</p>
 */
@Component
public class AdapterChannelBillProvider implements ChannelBillProvider {

    private static final Logger log = LoggerFactory.getLogger(AdapterChannelBillProvider.class);

    private final Map<String, PaymentChannelPort> channels;
    private final MerchantRouteResolver merchantRouteResolver;

    public AdapterChannelBillProvider(List<PaymentChannelPort> channelAdapters,
                                      MerchantRouteResolver merchantRouteResolver) {
        this.channels = channelAdapters.stream()
                .collect(Collectors.toUnmodifiableMap(PaymentChannelPort::channelCode, Function.identity()));
        this.merchantRouteResolver = merchantRouteResolver;
    }

    @Override
    public Optional<List<ChannelBillEntry>> fetch(AppContext context, String channelCode, LocalDate bizDate) {
        PaymentChannelPort channel = channels.get(channelCode);
        if (channel == null) {
            return Optional.empty();
        }
        ChannelBillQuery query = new ChannelBillQuery(channelCode, bizDate.toString());
        try {
            MerchantRoute route = merchantRouteResolver.resolve(
                    context.appId(), context.tenantId(), channelCode);
            return channel.fetchBill(query, route.credentials());
        } catch (SystemException e) {
            log.warn("渠道账单不可用，退化为本地流水核对 channel={} bizDate={}: {}",
                    channelCode, bizDate, e.getMessage());
            return Optional.empty();
        }
    }
}
