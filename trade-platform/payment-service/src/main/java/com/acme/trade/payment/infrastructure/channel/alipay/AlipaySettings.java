package com.acme.trade.payment.infrastructure.channel.alipay;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/**
 * 支付宝渠道的环境变量兜底配置（单主体部署）。
 *
 * <p>凭证优先级：商户渠道绑定表 {@code merchant_channel_binding.credential_ciphertext}
 * （加密、可按应用/租户/商户路由）&gt; 本组件读取的部署环境变量。
 * 环境变量只通过容器/密钥系统注入，不写入仓库与镜像。</p>
 */
@Component
public class AlipaySettings {

    /** 支付宝开放平台应用 APPID。 */
    @Value("${ALIPAY_APP_ID:}")
    public String appId = "";

    /** 应用私钥（Base64 PKCS8，不含 PEM 头尾）。 */
    @Value("${ALIPAY_PRIVATE_KEY:}")
    public String privateKey = "";

    /** 支付宝公钥（Base64 X509，不含 PEM 头尾），用于异步通知验签。 */
    @Value("${ALIPAY_PUBLIC_KEY:}")
    public String publicKey = "";

    /** 网关地址；正式环境默认 openapi.alipay.com，沙箱可设为 openapi-sandbox.dl.alipaydev.com。 */
    @Value("${ALIPAY_GATEWAY:https://openapi.alipay.com/gateway.do}")
    public String gateway = "https://openapi.alipay.com/gateway.do";

    /** 异步通知公网地址，例如 https://pay.example.com/api/v1/channel-callbacks/ALIPAY。 */
    @Value("${ALIPAY_NOTIFY_URL:}")
    public String notifyUrl = "";

    /**
     * 回调通知中的支付宝 APPID 无法直接对应平台商户主体；单主体部署下统一路由到该平台商户。
     * 多主体场景应改为 appId → merchantId 映射表。
     */
    @Value("${TRADE_ALIPAY_DEFAULT_MERCHANT_ID:MERCHANT_DEFAULT}")
    public String defaultMerchantId = "MERCHANT_DEFAULT";
}
