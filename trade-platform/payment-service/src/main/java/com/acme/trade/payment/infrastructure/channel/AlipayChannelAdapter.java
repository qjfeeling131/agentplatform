package com.acme.trade.payment.infrastructure.channel;

import com.acme.trade.payment.domain.port.ChannelPayRequest;
import com.acme.trade.payment.domain.port.ChannelPayResult;
import com.acme.trade.payment.domain.port.ChannelRefundRequest;
import com.acme.trade.payment.domain.port.ChannelRefundResult;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 支付宝适配器。
 *
 * <p>当前为“接口桩”：返回 PENDING 与收银台跳转参数，真实接入需补充 RSA2 签名/验签与 alipay.trade.* 接口调用。</p>
 */
@Component
public class AlipayChannelAdapter extends AbstractHmacChannelAdapter {

    private static final Logger log = LoggerFactory.getLogger(AlipayChannelAdapter.class);
    public static final String CHANNEL_CODE = "ALIPAY";

    public AlipayChannelAdapter(ObjectMapper objectMapper) {
        super(objectMapper);
    }

    @Override
    public String channelCode() {
        return CHANNEL_CODE;
    }

    @Override
    public ChannelPayResult pay(ChannelPayRequest request, Map<String, String> credentials) {
        log.warn("支付宝适配器为桩实现，仅返回收银台参数 paymentNo={}", request.paymentNo());
        Map<String, Object> credential = new LinkedHashMap<>();
        credential.put("provider", CHANNEL_CODE);
        credential.put("tradeNo", "ali" + request.paymentNo());
        credential.put("orderString", "alipay_sdk=alipay-sdk&out_trade_no=" + request.paymentNo());
        credential.put("amount", request.amount());
        return ChannelPayResult.pending(null, toJson(credential));
    }

    @Override
    public ChannelRefundResult refund(ChannelRefundRequest request, Map<String, String> credentials) {
        log.warn("支付宝适配器为桩实现，退款结果需以回调或查询为准 refundNo={}", request.refundNo());
        return ChannelRefundResult.processing(null);
    }
}
