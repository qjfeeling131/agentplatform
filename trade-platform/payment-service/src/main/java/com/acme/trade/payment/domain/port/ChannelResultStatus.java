package com.acme.trade.payment.domain.port;

/**
 * 渠道交互结果状态。
 */
public enum ChannelResultStatus {

    /** 渠道明确返回成功 */
    SUCCESS,
    /** 渠道已受理但结果未定（如异步支付） */
    PENDING,
    /** 结果未知（超时、网络异常），必须主动查询或对账确认 */
    UNKNOWN,
    /** 渠道明确返回失败 */
    FAILED
}
