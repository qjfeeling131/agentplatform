package com.acme.trade.payment.infrastructure.channel;

import com.acme.trade.payment.domain.port.ChannelPayRequest;
import com.acme.trade.payment.domain.port.ChannelPayResult;
import com.acme.trade.payment.domain.port.ChannelRefundRequest;
import com.acme.trade.payment.domain.port.ChannelRefundResult;
import com.acme.trade.shared.error.TradeErrorCode;
import com.fasterxml.jackson.databind.ObjectMapper;

import java.util.Map;

/**
 * 微信支付适配器。
 *
 * <p>真实支付与退款能力尚未接入，不注册为生产 Bean；保留通知解析能力供异步编排测试使用。</p>
 */
public class WechatPayChannelAdapter extends AbstractHmacChannelAdapter {
    public static final String CHANNEL_CODE = "WECHAT_PAY";

    public WechatPayChannelAdapter(ObjectMapper objectMapper) {
        super(objectMapper);
    }

    @Override
    public String channelCode() {
        return CHANNEL_CODE;
    }

    @Override
    public ChannelPayResult pay(ChannelPayRequest request, Map<String, String> credentials) {
        return ChannelPayResult.failed(
                TradeErrorCode.PAYMENT_CHANNEL_UNSUPPORTED.name(), "微信支付渠道未启用");
    }

    @Override
    public ChannelRefundResult refund(ChannelRefundRequest request, Map<String, String> credentials) {
        return ChannelRefundResult.failed(
                TradeErrorCode.PAYMENT_CHANNEL_UNSUPPORTED.name(), "微信支付渠道未启用");
    }
}
