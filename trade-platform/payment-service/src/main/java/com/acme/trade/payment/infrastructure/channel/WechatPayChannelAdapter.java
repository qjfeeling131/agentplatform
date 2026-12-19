package com.acme.trade.payment.infrastructure.channel;

import com.acme.trade.payment.domain.port.ChannelPayRequest;
import com.acme.trade.payment.domain.port.ChannelPayResult;
import com.acme.trade.payment.domain.port.ChannelRefundRequest;
import com.acme.trade.payment.domain.port.ChannelRefundResult;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 微信支付适配器（未接入真实渠道，因此不注册为 Spring Bean）。
 *
 * <p>当前为“接口桩”：仅生成预支付参数结构并返回 PENDING，等待渠道异步回调改变状态。
 * 真实接入需补充：统一下单 API 调用、平台证书验签、回调报文 AES-GCM 解密、退款 API 调用。
 * 在完成真实接入前保持不注册，确保生产调用返回 {@code PAYMENT_CHANNEL_UNSUPPORTED}，
 * 而不是拿到伪造的预支付凭证。</p>
 */
public class WechatPayChannelAdapter extends AbstractHmacChannelAdapter {

    private static final Logger log = LoggerFactory.getLogger(WechatPayChannelAdapter.class);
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
        log.warn("微信支付适配器为桩实现，仅返回预支付参数 paymentNo={}", request.paymentNo());
        Map<String, Object> credential = new LinkedHashMap<>();
        credential.put("provider", CHANNEL_CODE);
        credential.put("prepayId", "wx" + request.paymentNo());
        credential.put("paymentMethod", request.paymentMethod());
        credential.put("package", "prepay_id=wx" + request.paymentNo());
        credential.put("amount", request.amount());
        return ChannelPayResult.pending(null, toJson(credential));
    }

    @Override
    public ChannelRefundResult refund(ChannelRefundRequest request, Map<String, String> credentials) {
        log.warn("微信支付适配器为桩实现，退款结果需以回调或查询为准 refundNo={}", request.refundNo());
        return ChannelRefundResult.processing(null);
    }
}
