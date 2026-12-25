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

    @Override
    public ChannelPayResult queryPayment(ChannelPayRequest request, Map<String, String> credentials) {
        // Mock 渠道支付同步成功，主动查询同样返回成功，用于验证 UNKNOWN/超时支付的补偿闭环。
        Map<String, Object> credential = new LinkedHashMap<>();
        credential.put("provider", CHANNEL_CODE);
        credential.put("paymentNo", request.paymentNo());
        credential.put("amount", request.amount());
        credential.put("currency", request.currency());
        return ChannelPayResult.success("MOCK" + request.paymentNo(), toJson(credential));
    }

    @Override
    public ChannelRefundResult queryRefund(ChannelRefundRequest request, Map<String, String> credentials) {
        // REF-006：Mock 渠道的退款在渠道侧必然成功。对系统中存在的 MOCK 退款单（refundNo 为准）
        // 返回确定性 SUCCESS 与 MOCKR 前缀渠道退款号，保证补偿任务可把 PROCESSING 收敛到 SUCCEEDED，
        // 绝不返回会被误判为 FAILED 的结果。
        return ChannelRefundResult.success("MOCKR" + request.refundNo());
    }
}
