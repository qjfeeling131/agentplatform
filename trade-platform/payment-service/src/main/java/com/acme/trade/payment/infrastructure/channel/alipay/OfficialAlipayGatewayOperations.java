package com.acme.trade.payment.infrastructure.channel.alipay;

import com.alipay.api.AlipayApiException;
import com.alipay.api.AlipayClient;
import com.alipay.api.DefaultAlipayClient;
import com.alipay.api.request.AlipayDataDataserviceBillDownloadurlQueryRequest;
import com.alipay.api.request.AlipayTradePrecreateRequest;
import com.alipay.api.request.AlipayTradeQueryRequest;
import com.alipay.api.request.AlipayTradeRefundRequest;
import com.alipay.api.response.AlipayDataDataserviceBillDownloadurlQueryResponse;
import com.alipay.api.response.AlipayTradePrecreateResponse;
import com.alipay.api.response.AlipayTradeQueryResponse;
import com.alipay.api.response.AlipayTradeRefundResponse;
import com.alipay.api.domain.AlipayDataDataserviceBillDownloadurlQueryModel;
import com.alipay.api.domain.AlipayTradePrecreateModel;
import com.alipay.api.domain.AlipayTradeQueryModel;
import com.alipay.api.domain.AlipayTradeRefundModel;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.math.RoundingMode;

/**
 * 基于支付宝官方 SDK {@code com.alipay.sdk:alipay-sdk-java} 的真实网关实现。
 *
 * <p>本类是 payment-service 中唯一直接依赖支付宝 SDK request/response 模型的地方；
 * 每次调用按商户凭证构建 {@link AlipayClient}，以支持后续多商户/多应用路由。</p>
 */
@Component
public class OfficialAlipayGatewayOperations implements AlipayGatewayOperations {

    private static final String FORMAT_JSON = "json";
    private static final String CHARSET_UTF8 = "UTF-8";

    @Override
    public Precreate precreate(Credential credential, String outTradeNo, long amountFen, String subject) {
        AlipayTradePrecreateRequest request = new AlipayTradePrecreateRequest();
        AlipayTradePrecreateModel model = new AlipayTradePrecreateModel();
        model.setOutTradeNo(outTradeNo);
        model.setTotalAmount(fenToYuan(amountFen));
        model.setSubject(subject);
        model.setTimeoutExpress("15m");
        request.setBizModel(model);
        if (hasText(credential.notifyUrl())) {
            request.setNotifyUrl(credential.notifyUrl());
        }
        try {
            AlipayTradePrecreateResponse response = client(credential).execute(request);
            // 预下单阶段支付宝交易尚未生成，响应不含 tradeNo；渠道流水号以异步通知或交易查询为准。
            return new Precreate(
                    response.isSuccess(),
                    response.getQrCode(),
                    null,
                    response.getCode(),
                    firstText(response.getSubCode(), response.getMsg()));
        } catch (AlipayApiException e) {
            throw new GatewayException("支付宝预下单调用失败 outTradeNo=" + outTradeNo + " : " + e.getErrMsg(), e);
        }
    }

    @Override
    public Query query(Credential credential, String outTradeNo) {
        AlipayTradeQueryRequest request = new AlipayTradeQueryRequest();
        AlipayTradeQueryModel model = new AlipayTradeQueryModel();
        model.setOutTradeNo(outTradeNo);
        request.setBizModel(model);
        try {
            AlipayTradeQueryResponse response = client(credential).execute(request);
            return new Query(
                    response.getTradeStatus(),
                    response.getTradeNo(),
                    response.getTotalAmount(),
                    response.getCode(),
                    firstText(response.getSubCode(), response.getSubMsg(), response.getMsg()));
        } catch (AlipayApiException e) {
            throw new GatewayException("支付宝交易查询失败 outTradeNo=" + outTradeNo + " : " + e.getErrMsg(), e);
        }
    }

    @Override
    public Refund refund(Credential credential, String outTradeNo, String outRequestNo,
                         long amountFen, String reason) {
        AlipayTradeRefundRequest request = new AlipayTradeRefundRequest();
        AlipayTradeRefundModel model = new AlipayTradeRefundModel();
        model.setOutTradeNo(outTradeNo);
        model.setOutRequestNo(outRequestNo);
        model.setRefundAmount(fenToYuan(amountFen));
        if (hasText(reason)) {
            model.setRefundReason(reason);
        }
        request.setBizModel(model);
        try {
            AlipayTradeRefundResponse response = client(credential).execute(request);
            return new Refund(
                    response.isSuccess(),
                    response.getTradeNo(),
                    response.getFundChange(),
                    response.getCode(),
                    firstText(response.getSubCode(), response.getSubMsg(), response.getMsg()));
        } catch (AlipayApiException e) {
            throw new GatewayException("支付宝退款调用失败 outTradeNo=" + outTradeNo
                    + " outRequestNo=" + outRequestNo + " : " + e.getErrMsg(), e);
        }
    }

    @Override
    public BillUrl billDownloadUrl(Credential credential, String billDate) {
        AlipayDataDataserviceBillDownloadurlQueryRequest request =
                new AlipayDataDataserviceBillDownloadurlQueryRequest();
        AlipayDataDataserviceBillDownloadurlQueryModel model =
                new AlipayDataDataserviceBillDownloadurlQueryModel();
        model.setBillType("trade");
        model.setBillDate(billDate);
        request.setBizModel(model);
        try {
            AlipayDataDataserviceBillDownloadurlQueryResponse response = client(credential).execute(request);
            if (!response.isSuccess() || !hasText(response.getBillDownloadUrl())) {
                throw new GatewayException("支付宝账单下载地址查询失败 billDate=" + billDate
                        + " code=" + response.getCode() + " message="
                        + firstText(response.getSubMsg(), response.getMsg()));
            }
            return new BillUrl(response.getBillDownloadUrl());
        } catch (AlipayApiException e) {
            throw new GatewayException("支付宝账单下载地址查询失败 billDate=" + billDate + " : " + e.getErrMsg(), e);
        }
    }

    private AlipayClient client(Credential c) {
        // 经典七参构造在 4.x 全版本可用；signType 一般为 RSA2。
        return new DefaultAlipayClient(
                c.gateway(), c.appId(), c.privateKey(),
                FORMAT_JSON, CHARSET_UTF8, c.alipayPublicKey(), c.signType());
    }

    /** 分（long）→ 元（两位小数字符串），支付宝金额单位为元。 */
    static String fenToYuan(long amountFen) {
        return BigDecimal.valueOf(amountFen)
                .movePointLeft(2)
                .setScale(2, RoundingMode.HALF_UP)
                .toPlainString();
    }

    /** 元字符串 → 分（long），用于异步通知金额核对。 */
    static long yuanToFen(String yuan) {
        if (!hasText(yuan)) {
            return 0L;
        }
        return new BigDecimal(yuan.trim())
                .setScale(2, RoundingMode.HALF_UP)
                .movePointRight(2)
                .longValueExact();
    }

    private static boolean hasText(String s) {
        return s != null && !s.isBlank();
    }

    private static String firstText(String... parts) {
        for (String p : parts) {
            if (hasText(p)) {
                return p;
            }
        }
        return null;
    }
}
