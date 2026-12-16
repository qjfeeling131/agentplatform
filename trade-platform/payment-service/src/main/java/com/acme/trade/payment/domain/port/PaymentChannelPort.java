package com.acme.trade.payment.domain.port;

import java.util.Map;

/**
 * 支付渠道适配端口。
 *
 * <p>实现位于基础设施层（微信/支付宝/Mock），领域与用例层只依赖本接口，
 * 因此可以在无渠道 SDK 的环境下完成全链路测试。</p>
 */
public interface PaymentChannelPort {

    /**
     * 渠道编码，如 WECHAT_PAY / ALIPAY / MOCK。
     */
    String channelCode();

    ChannelPayResult pay(ChannelPayRequest request, Map<String, String> credentials);

    ChannelRefundResult refund(ChannelRefundRequest request, Map<String, String> credentials);

    /**
     * 主动查询支付结果，用于 UNKNOWN/超时支付单的补偿核对。
     *
     * <p>默认返回 UNKNOWN，表示该渠道尚未实现主动查询；实现方应在查询到明确终态时返回
     * SUCCESS/FAILED，结果未定返回 PENDING，查询异常或无法确认返回 UNKNOWN。</p>
     */
    default ChannelPayResult queryPayment(ChannelPayRequest request, Map<String, String> credentials) {
        return ChannelPayResult.unknown("渠道 " + channelCode() + " 未实现主动查询");
    }

    /**
     * 解析通知报文（未验签，仅用于提取商户与单号），随后必须调用验签。
     */
    ChannelNotification parseNotification(String rawBody);

    /**
     * 验签，失败必须抛出 {@link com.acme.trade.shared.error.BusinessException}（SIGNATURE_INVALID）。
     */
    void verifyNotification(String rawBody, Map<String, String> headers, Map<String, String> credentials);
}
