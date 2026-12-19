package com.acme.trade.payment.infrastructure.channel;

import com.acme.trade.payment.domain.model.ClientContext;
import com.acme.trade.payment.domain.port.ChannelBillEntry;
import com.acme.trade.payment.domain.port.ChannelNotification;
import com.acme.trade.payment.domain.port.ChannelPayRequest;
import com.acme.trade.payment.domain.port.ChannelPayResult;
import com.acme.trade.payment.domain.port.ChannelRefundRequest;
import com.acme.trade.payment.domain.port.ChannelRefundResult;
import com.acme.trade.payment.domain.port.ChannelResultStatus;
import com.acme.trade.payment.infrastructure.channel.alipay.AlipayGatewayOperations;
import com.acme.trade.payment.infrastructure.channel.alipay.AlipaySettings;
import com.acme.trade.shared.error.BusinessException;
import com.acme.trade.shared.error.SystemException;
import com.acme.trade.shared.error.TradeErrorCode;
import com.alipay.api.internal.util.AlipaySignature;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayOutputStream;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.time.LocalDate;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;

/**
 * 支付宝适配器单元测试。
 *
 * <p>不访问真实支付宝网关：SDK 远程调用由 {@link FakeGateway} 替换；
 * 但异步通知签名/验签使用 JDK 运行时生成的真实 RSA2048 密钥对与官方
 * {@link AlipaySignature} 完成，能够真实验证签名拼接、验签与篡改拒绝逻辑。</p>
 */
class AlipayChannelAdapterTest {

    private static String privateKeyBase64;
    private static String publicKeyBase64;

    private final ObjectMapper objectMapper = new ObjectMapper();
    private final FakeGateway gateway = new FakeGateway();
    private final AlipayChannelAdapter adapter =
            new AlipayChannelAdapter(objectMapper, gateway, new AlipaySettings());

    @BeforeAll
    static void generateRsaKeyPair() throws Exception {
        KeyPairGenerator generator = KeyPairGenerator.getInstance("RSA");
        generator.initialize(2048);
        KeyPair keyPair = generator.generateKeyPair();
        privateKeyBase64 = Base64.getEncoder().encodeToString(keyPair.getPrivate().getEncoded());
        publicKeyBase64 = Base64.getEncoder().encodeToString(keyPair.getPublic().getEncoded());
    }

    private Map<String, String> merchantCredentials() {
        return Map.of(
                "app_id", "2021000000000000",
                "private_key", privateKeyBase64,
                "alipay_public_key", publicKeyBase64);
    }

    private ChannelPayRequest payRequest() {
        return new ChannelPayRequest(
                "PAY20261218001", "ATMP1", "ORD20261218001",
                "MERCHANT_DEFAULT", "ALIPAY", "QRCODE",
                "CNY", 119800L, ClientContext.empty());
    }

    @Test
    void payShouldReturnPendingQrCodeCredential() throws Exception {
        gateway.precreate = new AlipayGatewayOperations.Precreate(
                true, "https://qr.alipay.com/bax123", null, "10000", "Success");

        ChannelPayResult result = adapter.pay(payRequest(), merchantCredentials());

        assertEquals(ChannelResultStatus.PENDING, result.status());
        JsonNode payload = objectMapper.readTree(result.credentialPayload());
        assertEquals("ALIPAY", payload.get("provider").asText());
        assertEquals("QRCODE", payload.get("payMode").asText());
        assertEquals("https://qr.alipay.com/bax123", payload.get("qrCode").asText());
        assertEquals("PAY20261218001", payload.get("outTradeNo").asText());
        assertEquals(119800L, payload.get("amount").asLong());
        assertEquals("PAY20261218001", gateway.lastOutTradeNo);
        assertEquals(119800L, gateway.lastAmountFen);
    }

    @Test
    void gatewayNetworkFailureShouldMapToUnknownInsteadOfFailed() {
        gateway.precreateException =
                new AlipayGatewayOperations.GatewayException("connect timeout", new RuntimeException("boom"));

        ChannelPayResult result = adapter.pay(payRequest(), merchantCredentials());

        assertEquals(ChannelResultStatus.UNKNOWN, result.status());
        assertEquals("UNKNOWN", result.errorCode());
    }

    @Test
    void queryShouldMapAlipayTradeStatuses() {
        ChannelPayRequest request = payRequest();
        Map<String, String> credentials = merchantCredentials();

        gateway.query = new AlipayGatewayOperations.Query(
                "TRADE_SUCCESS", "2026121822001", "1198.00", "10000", "Success");
        ChannelPayResult success = adapter.queryPayment(request, credentials);
        assertEquals(ChannelResultStatus.SUCCESS, success.status());
        assertEquals("2026121822001", success.channelTradeNo());

        gateway.query = new AlipayGatewayOperations.Query(
                "WAIT_BUYER_PAY", null, null, "10000", "Wait");
        assertEquals(ChannelResultStatus.PENDING,
                adapter.queryPayment(request, credentials).status());

        gateway.query = new AlipayGatewayOperations.Query(
                "TRADE_CLOSED", "t2", null, "40004", "Trade Closed");
        ChannelPayResult closed = adapter.queryPayment(request, credentials);
        assertEquals(ChannelResultStatus.FAILED, closed.status());
        assertEquals("TRADE_CLOSED", closed.errorCode());
    }

    @Test
    void refundSuccessShouldMapToSuccessAndUseRefundNoAsOutRequestNo() {
        ChannelRefundRequest request = new ChannelRefundRequest(
                "REF20261218001", "PAY20261218001", "2026121822001",
                "MERCHANT_DEFAULT", "ALIPAY", "CNY", 5000L, "部分退款");
        gateway.refund = new AlipayGatewayOperations.Refund(
                true, "2026121822001", "Y", "10000", "Success");

        ChannelRefundResult result = adapter.refund(request, merchantCredentials());

        assertEquals(ChannelResultStatus.SUCCESS, result.status());
        assertEquals("REF20261218001", gateway.lastOutRequestNo);
        assertEquals("PAY20261218001", gateway.lastOutTradeNo);
        assertEquals(5000L, gateway.lastRefundAmountFen);
    }

    @Test
    void parsesUtf8BillByHeadersAndSkipsRefundAndSummaryRows() {
        String csv = "支付宝交易明细\r\n"
                + "业务类型,订单金额（元）,支付宝交易号,商户订单号,商品名称\r\n"
                + "交易,12.34,ALI-UTF8,\"PAY,WITH,COMMA\",测试商品\r\n"
                + "退款,12.34,ALI-REFUND,PAY-REFUND,测试商品\r\n"
                + "#汇总,12.34,,,\r\n";

        List<ChannelBillEntry> entries = AlipayChannelAdapter.parseBill(csv.getBytes(StandardCharsets.UTF_8));

        assertEquals(1, entries.size());
        assertEquals(new ChannelBillEntry("PAY,WITH,COMMA", "ALI-UTF8", 1234L), entries.get(0));
    }

    @Test
    void parsesGbkZipBill() throws Exception {
        String csv = "商户订单号,支付宝交易号,订单金额,业务类型\n"
                + "PAY-GBK,ALI-GBK,98.76,交易\n";
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        try (ZipOutputStream zip = new ZipOutputStream(bytes)) {
            zip.putNextEntry(new ZipEntry("trade.csv"));
            zip.write(csv.getBytes(Charset.forName("GBK")));
            zip.closeEntry();
        }

        List<ChannelBillEntry> entries = AlipayChannelAdapter.parseBill(bytes.toByteArray());

        assertEquals(List.of(new ChannelBillEntry("PAY-GBK", "ALI-GBK", 9876L)), entries);
    }

    @Test
    void billGatewayFailureIsDependencyUnavailable() {
        SystemException ex = assertThrows(SystemException.class,
                () -> adapter.fetchBill(merchantCredentials(), LocalDate.parse("2026-12-18")));

        assertEquals(TradeErrorCode.DEPENDENCY_UNAVAILABLE, ex.errorCode());
    }

    @Test
    void validSignedNotificationShouldParseAndVerify() throws Exception {
        Map<String, String> params = signedNotificationParams();
        String signContent = AlipaySignature.getSignCheckContentV1(params);
        params.put("sign", AlipaySignature.rsaSign(signContent, privateKeyBase64, "UTF-8", "RSA2"));
        String body = objectMapper.writeValueAsString(params);

        ChannelNotification notification = adapter.parseNotification(body);

        assertEquals("notify-001", notification.notificationId());
        assertEquals("MERCHANT_DEFAULT", notification.merchantId());
        assertEquals("PAY20261218001", notification.paymentNo());
        assertEquals("2026121822001", notification.channelTradeNo());
        assertEquals(ChannelResultStatus.SUCCESS, notification.resultStatus());
        assertEquals(119800L, notification.amount());
        assertEquals("CNY", notification.currency());
        assertNotNull(notification.occurredAt());

        assertDoesNotThrow(() -> adapter.verifyNotification(
                body, Map.of(), Map.of("alipay_public_key", publicKeyBase64)));
    }

    @Test
    void tamperedNotificationShouldFailSignatureVerification() throws Exception {
        Map<String, String> params = signedNotificationParams();
        String signContent = AlipaySignature.getSignCheckContentV1(params);
        params.put("sign", AlipaySignature.rsaSign(signContent, privateKeyBase64, "UTF-8", "RSA2"));

        Map<String, String> tampered = new LinkedHashMap<>(params);
        tampered.put("total_amount", "0.01");
        String tamperedBody = objectMapper.writeValueAsString(tampered);

        BusinessException ex = assertThrows(BusinessException.class, () ->
                adapter.verifyNotification(
                        tamperedBody, Map.of(), Map.of("alipay_public_key", publicKeyBase64)));
        assertEquals(TradeErrorCode.SIGNATURE_INVALID, ex.errorCode());
    }

    @Test
    void payWithoutAnyCredentialShouldFailFastWithSystemError() {
        AlipayChannelAdapter unconfigured =
                new AlipayChannelAdapter(objectMapper, gateway, new AlipaySettings());

        SystemException ex = assertThrows(SystemException.class,
                () -> unconfigured.pay(payRequest(), Map.of()));
        assertEquals(TradeErrorCode.SYSTEM_ERROR, ex.errorCode());
    }

    private Map<String, String> signedNotificationParams() {
        Map<String, String> params = new LinkedHashMap<>();
        params.put("app_id", "2021000000000000");
        params.put("charset", "utf-8");
        params.put("out_trade_no", "PAY20261218001");
        params.put("trade_no", "2026121822001");
        params.put("trade_status", "TRADE_SUCCESS");
        params.put("total_amount", "1198.00");
        params.put("receipt_amount", "1198.00");
        params.put("notify_id", "notify-001");
        params.put("notify_time", "2026-12-18 16:00:00");
        params.put("sign_type", "RSA2");
        return params;
    }

    /**
     * 内存网关：记录入参并返回测试预置结果，不发起任何网络调用。
     */
    static class FakeGateway implements AlipayGatewayOperations {
        private Precreate precreate;
        private Query query;
        private Refund refund;
        private GatewayException precreateException;

        private String lastOutTradeNo;
        private String lastOutRequestNo;
        private long lastAmountFen;
        private long lastRefundAmountFen;

        @Override
        public Precreate precreate(Credential credential, String outTradeNo,
                                   long amountFen, String subject) {
            this.lastOutTradeNo = outTradeNo;
            this.lastAmountFen = amountFen;
            if (precreateException != null) {
                throw precreateException;
            }
            return precreate;
        }

        @Override
        public Query query(Credential credential, String outTradeNo) {
            this.lastOutTradeNo = outTradeNo;
            return query;
        }

        @Override
        public Refund refund(Credential credential, String outTradeNo, String outRequestNo,
                             long amountFen, String reason) {
            this.lastOutTradeNo = outTradeNo;
            this.lastOutRequestNo = outRequestNo;
            this.lastRefundAmountFen = amountFen;
            return refund;
        }
    }
}
