package com.acme.trade.payment.application.view;

/**
 * 发起支付结果视图。
 *
 * @param credentialPayload 渠道返回的支付凭证（前端 SDK 参数），不含密钥
 */
public record PayResultView(
        String paymentNo,
        String attemptNo,
        String paymentStatus,
        String channelTradeNo,
        String credentialPayload,
        String errorCode,
        String errorMessage) {
}
