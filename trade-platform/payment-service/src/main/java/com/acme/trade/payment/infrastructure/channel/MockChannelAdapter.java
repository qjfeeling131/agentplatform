package com.acme.trade.payment.infrastructure.channel;

import com.acme.trade.payment.domain.port.ChannelPayRequest;
import com.acme.trade.payment.domain.port.ChannelPayResult;
import com.acme.trade.payment.domain.port.ChannelRefundRequest;
import com.acme.trade.payment.domain.port.ChannelRefundResult;
import org.springframework.stereotype.Component;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

/**
 * Mock 渠道：同步返回成功，用于本地闭环联调与自动化测试。
 */
@Component
public class MockChannelAdapter extends AbstractHmacChannelAdapter {

    public static final String CHANNEL_CODE = "MOCK";

    public MockChannelAdapter(com.fasterxml.jackson.databind.ObjectMapper objectMapper) {
        super(objectMapper);
    }

    @Override
    public String channelCode() {
        return CHANNEL_CODE;
    }

    @Override
    public ChannelPayResult pay(ChannelPayRequest request, Map<String, String> credentials) {
        String channelTradeNo = "MOCK" + UUID.randomUUID().toString().replace("-", "").substring(0, 16).toUpperCase();
        Map<String, Object> credential = new LinkedHashMap<>();
        credential.put("provider", CHANNEL_CODE);
        credential.put("paymentNo", request.paymentNo());
        credential.put("channelTradeNo", channelTradeNo);
        credential.put("amount", request.amount());
        credential.put("currency", request.currency());
        return ChannelPayResult.success(channelTradeNo, toJson(credential));
    }

    @Override
    public ChannelRefundResult refund(ChannelRefundRequest request, Map<String, String> credentials) {
        String channelRefundNo = "MOCKREF" + UUID.randomUUID().toString().replace("-", "").substring(0, 16).toUpperCase();
        return ChannelRefundResult.success(channelRefundNo);
    }
}
