package com.acme.trade.payment.infrastructure.channel;

import com.acme.trade.payment.domain.port.ChannelBillEntry;
import com.acme.trade.payment.domain.port.ChannelBillProvider;
import com.acme.trade.payment.domain.port.MerchantRoute;
import com.acme.trade.payment.domain.port.MerchantRouteResolver;
import com.acme.trade.payment.domain.port.PaymentChannelPort;
import com.acme.trade.shared.context.AppContext;
import com.acme.trade.shared.error.SystemException;
import com.acme.trade.shared.error.TradeErrorCode;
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
 * 将应用维度的商户凭证解析与渠道适配器账单能力连接起来。
 */
@Component
public class AdapterChannelBillProvider implements ChannelBillProvider {

    private static final Logger log = LoggerFactory.getLogger(AdapterChannelBillProvider.class);

    private final MerchantRouteResolver merchantRouteResolver;
    private final Map<String, PaymentChannelPort> channels;

    public AdapterChannelBillProvider(MerchantRouteResolver merchantRouteResolver,
                                      List<PaymentChannelPort> channelAdapters) {
        this.merchantRouteResolver = merchantRouteResolver;
        this.channels = channelAdapters.stream()
                .collect(Collectors.toUnmodifiableMap(PaymentChannelPort::channelCode, Function.identity()));
    }

    @Override
    public Optional<List<ChannelBillEntry>> fetchBill(AppContext context, String channelCode, LocalDate bizDate) {
        PaymentChannelPort channel = channels.get(channelCode);
        if (channel == null) {
            return Optional.empty();
        }
        try {
            MerchantRoute route = merchantRouteResolver.resolve(
                    context.appId(), context.tenantId(), channelCode);
            return channel.fetchBill(route.credentials(), bizDate);
        } catch (SystemException e) {
            if (e.errorCode() == TradeErrorCode.DEPENDENCY_UNAVAILABLE) {
                throw e;
            }
            log.warn("渠道账单凭证不可用 app={} tenant={} channel={}: {}",
                    context.appId(), context.tenantId(), channelCode, e.getMessage());
            return Optional.empty();
        }
    }
}
