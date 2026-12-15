package com.acme.trade.payment.domain.port;

import java.util.Map;

/**
 * 商户渠道路由结果：支付中心按租户/应用/渠道策略选定商户主体与渠道凭证。
 */
public record MerchantRoute(String merchantId, String channelCode, Map<String, String> credentials) {

    public MerchantRoute {
        credentials = credentials == null ? Map.of() : Map.copyOf(credentials);
    }
}
