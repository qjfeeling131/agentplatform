package com.acme.trade.payment.infrastructure.channel.alipay;

/**
 * 支付宝开放平台网关操作抽象。
 *
 * <p>适配器只依赖本接口与平台内的轻量结果记录；官方 SDK 的 request/response 类型
 * 仅出现在 {@link OfficialAlipayGatewayOperations} 中，便于在无商户凭证、无网络的
 * 单元测试里用内存实现替换真实网关。</p>
 */
public interface AlipayGatewayOperations {

    /**
     * 当面付预下单（alipay.trade.precreate），成功返回二维码链接。
     */
    Precreate precreate(Credential credential, String outTradeNo, long amountFen, String subject);

    /**
     * 交易查询（alipay.trade.query），用于支付补偿与对账核对。
     */
    Query query(Credential credential, String outTradeNo);

    /**
     * 退款（alipay.trade.refund），{@code outRequestNo} 使用平台退款单号以支持部分退款幂等。
     */
    Refund refund(Credential credential, String outTradeNo, String outRequestNo,
                  long amountFen, String reason);

    /**
     * 对账单下载地址查询（alipay.data.dataservice.bill.downloadurl.query）。
     *
     * <p>默认返回不支持，便于无账单能力的测试网关沿用最小实现。</p>
     */
    default BillUrl billDownloadUrl(Credential credential, String billDate) {
        return new BillUrl(false, null, "NOT_SUPPORTED", "未实现对账单下载");
    }

    /**
     * 支付宝商户凭证。所有密钥均为 Base64 文本（PKCS8 应用私钥 / X509 支付宝公钥），
     * 不允许写入代码仓库；来源为加密的商户渠道绑定或环境变量。
     */
    record Credential(String appId, String privateKey, String alipayPublicKey,
                      String gateway, String signType, String notifyUrl) {
    }

    /**
     * 预下单结果。{@code success} 对应 SDK 响应码 10000；业务失败时携带 code/message。
     */
    record Precreate(boolean success, String qrCode, String tradeNo, String code, String message) {
    }

    /**
     * 交易查询结果，{@code tradeStatus} 为支付宝原始交易状态
     * （WAIT_BUYER_PAY / TRADE_SUCCESS / TRADE_FINISHED / TRADE_CLOSED）。
     */
    record Query(String tradeStatus, String tradeNo, String totalAmount, String code, String message) {
    }

    /**
     * 退款结果。{@code fundChange=Y} 表示本次退款实际发生资金变动。
     */
    record Refund(boolean success, String tradeNo, String fundChange, String code, String message) {
    }

    /**
     * 对账单下载结果。{@code url} 为带签名的临时下载地址，有效期由支付宝控制。
     */
    record BillUrl(boolean success, String url, String code, String message) {
    }

    /**
     * 调用支付宝网关发生网络/协议级异常时抛出，由适配器映射为 UNKNOWN 而非误判失败。
     */
    class GatewayException extends RuntimeException {

        @java.io.Serial
        private static final long serialVersionUID = 1L;

        public GatewayException(String message, Throwable cause) {
            super(message, cause);
        }
    }
}
