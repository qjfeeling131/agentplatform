package com.acme.trade.payment.domain.port;

/**
 * 商户主体与渠道配置解析端口。
 */
public interface MerchantRouteResolver {

    /**
     * 按应用 + 租户 + 渠道选择优先级最高的可用商户渠道绑定。
     *
     * @throws com.acme.trade.shared.error.BusinessException 未找到可用配置
     */
    MerchantRoute resolve(String appId, String tenantId, String channelCode);

    /**
     * 渠道回调验签所需的商户凭证（按商户主体 + 渠道查询）。
     */
    MerchantRoute resolveByMerchant(String merchantId, String channelCode);
}
