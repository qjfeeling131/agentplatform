package com.acme.trade.payment.infrastructure.channel;

import com.acme.trade.payment.domain.port.ChannelBillEntry;
import com.acme.trade.payment.domain.port.ChannelNotification;
import com.acme.trade.payment.domain.port.ChannelPayRequest;
import com.acme.trade.payment.domain.port.ChannelPayResult;
import com.acme.trade.payment.domain.port.ChannelRefundRequest;
import com.acme.trade.payment.domain.port.ChannelRefundResult;
import com.acme.trade.payment.domain.port.ChannelResultStatus;
import com.acme.trade.payment.domain.port.PaymentChannelPort;
import com.acme.trade.payment.infrastructure.channel.alipay.AlipayGatewayOperations;
import com.acme.trade.payment.infrastructure.channel.alipay.AlipaySettings;
import com.acme.trade.shared.error.BusinessException;
import com.acme.trade.shared.error.SystemException;
import com.acme.trade.shared.error.TradeErrorCode;
import com.alipay.api.AlipayApiException;
import com.alipay.api.internal.util.AlipaySignature;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.ByteBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.Charset;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

/**
 * 支付宝官方渠道适配器（当面付扫码支付）。
 *
 * <p>职责边界：</p>
 * <ul>
 *   <li>本类负责平台模型 ↔ 支付宝报文的字段/状态/金额映射、异步通知解析与 RSA2 验签；</li>
 *   <li>真实 HTTPS 调用与官方 SDK 类型封装在 {@link AlipayGatewayOperations} /
 *       {@code OfficialAlipayGatewayOperations}，便于无凭证单测替换；</li>
 *   <li>凭证优先取加密的商户渠道绑定，缺失项回退到部署环境变量（见 {@link AlipaySettings}）。</li>
 * </ul>
 *
 * <p>支付下单走 {@code alipay.trade.precreate}，返回二维码凭证且状态为 PENDING，
 * 最终结果以异步通知或 {@code alipay.trade.query} 补偿为准；退款走 {@code alipay.trade.refund}，
 * 以平台退款单号作为 out_request_no 保证部分退款幂等。</p>
 */
@Component
public class AlipayChannelAdapter implements PaymentChannelPort {

    private static final Logger log = LoggerFactory.getLogger(AlipayChannelAdapter.class);

    public static final String CHANNEL_CODE = "ALIPAY";
    private static final String DEFAULT_SIGN_TYPE = "RSA2";
    private static final ZoneId ALIPAY_ZONE = ZoneId.of("Asia/Shanghai");
    private static final DateTimeFormatter NOTIFY_TIME_FORMATTER =
            DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");

    private final ObjectMapper objectMapper;
    private final AlipayGatewayOperations gateway;
    private final AlipaySettings settings;
    private final HttpClient httpClient;

    @Autowired
    public AlipayChannelAdapter(ObjectMapper objectMapper,
                                AlipayGatewayOperations gateway,
                                AlipaySettings settings) {
        this(objectMapper, gateway, settings, HttpClient.newBuilder()
                .connectTimeout(Duration.ofSeconds(10))
                .followRedirects(HttpClient.Redirect.NORMAL)
                .build());
    }

    public AlipayChannelAdapter(ObjectMapper objectMapper,
                                AlipayGatewayOperations gateway,
                                AlipaySettings settings,
                                HttpClient httpClient) {
        this.objectMapper = objectMapper;
        this.gateway = gateway;
        this.settings = settings;
        this.httpClient = httpClient;
    }

    @Override
    public String channelCode() {
        return CHANNEL_CODE;
    }

    @Override
    public Optional<List<ChannelBillEntry>> fetchBill(Map<String, String> credentials, LocalDate billDate) {
        AlipayGatewayOperations.Credential credential = credential(credentials);
        try {
            AlipayGatewayOperations.BillUrl billUrl = gateway.billDownloadUrl(credential, billDate.toString());
            if (billUrl == null || isBlank(billUrl.url())) {
                throw new SystemException(TradeErrorCode.DEPENDENCY_UNAVAILABLE,
                        "支付宝未返回账单下载地址 billDate=" + billDate);
            }
            HttpRequest request = HttpRequest.newBuilder(URI.create(billUrl.url().trim()))
                    .timeout(Duration.ofSeconds(30))
                    .GET()
                    .build();
            HttpResponse<byte[]> response = httpClient.send(request, HttpResponse.BodyHandlers.ofByteArray());
            if (response.statusCode() < 200 || response.statusCode() >= 300) {
                throw new SystemException(TradeErrorCode.DEPENDENCY_UNAVAILABLE,
                        "支付宝账单下载失败 billDate=" + billDate + " httpStatus=" + response.statusCode());
            }
            return Optional.of(parseBill(response.body()));
        } catch (SystemException e) {
            throw e;
        } catch (AlipayGatewayOperations.GatewayException | IOException | IllegalArgumentException e) {
            throw new SystemException(TradeErrorCode.DEPENDENCY_UNAVAILABLE,
                    "支付宝账单下载失败 billDate=" + billDate + ": " + e.getMessage(), e);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new SystemException(TradeErrorCode.DEPENDENCY_UNAVAILABLE,
                    "支付宝账单下载被中断 billDate=" + billDate, e);
        }
    }

    @Override
    public ChannelPayResult pay(ChannelPayRequest request, Map<String, String> credentials) {
        AlipayGatewayOperations.Credential credential = credential(credentials);
        String subject = "EAP交易订单 " + request.orderNo();
        try {
            AlipayGatewayOperations.Precreate result = gateway.precreate(
                    credential, request.paymentNo(), request.amount(), subject);
            if (!result.success()) {
                log.warn("支付宝预下单业务失败 paymentNo={} code={} message={}",
                        request.paymentNo(), result.code(), result.message());
                return ChannelPayResult.failed(
                        result.code() == null ? "ALIPAY_PRECREATE_FAILED" : result.code(),
                        result.message());
            }
            Map<String, Object> payload = new LinkedHashMap<>();
            payload.put("provider", CHANNEL_CODE);
            payload.put("payMode", "QRCODE");
            payload.put("qrCode", result.qrCode());
            payload.put("outTradeNo", request.paymentNo());
            payload.put("amount", request.amount());
            payload.put("currency", request.currency());
            return ChannelPayResult.pending(result.tradeNo(), toJson(payload));
        } catch (AlipayGatewayOperations.GatewayException e) {
            // 网络/协议异常不能判定为失败，交给查询补偿与对账。
            log.warn("支付宝预下单结果未知 paymentNo={}: {}", request.paymentNo(), e.getMessage());
            return ChannelPayResult.unknown(e.getMessage());
        }
    }

    @Override
    public ChannelPayResult queryPayment(ChannelPayRequest request, Map<String, String> credentials) {
        AlipayGatewayOperations.Credential credential = credential(credentials);
        try {
            AlipayGatewayOperations.Query query = gateway.query(credential, request.paymentNo());
            String tradeStatus = query.tradeStatus();
            if (isBlank(tradeStatus)) {
                return ChannelPayResult.unknown("支付宝查询未返回 tradeStatus code=" + query.code());
            }
            return switch (tradeStatus.trim()) {
                case "TRADE_SUCCESS", "TRADE_FINISHED" -> {
                    Map<String, Object> payload = new LinkedHashMap<>();
                    payload.put("tradeStatus", tradeStatus);
                    payload.put("totalAmount", query.totalAmount());
                    yield ChannelPayResult.success(query.tradeNo(), toJson(payload));
                }
                case "WAIT_BUYER_PAY" -> ChannelPayResult.pending(query.tradeNo(), null);
                case "TRADE_CLOSED" ->
                        ChannelPayResult.failed("TRADE_CLOSED", query.message());
                default -> ChannelPayResult.unknown("未识别的支付宝交易状态: " + tradeStatus);
            };
        } catch (AlipayGatewayOperations.GatewayException e) {
            log.warn("支付宝交易查询结果未知 paymentNo={}: {}", request.paymentNo(), e.getMessage());
            return ChannelPayResult.unknown(e.getMessage());
        }
    }

    @Override
    public ChannelRefundResult refund(ChannelRefundRequest request, Map<String, String> credentials) {
        AlipayGatewayOperations.Credential credential = credential(credentials);
        try {
            AlipayGatewayOperations.Refund result = gateway.refund(
                    credential, request.paymentNo(), request.refundNo(),
                    request.amount(), request.reason());
            if (result.success()) {
                // 支付宝退款无独立渠道退款单号，平台退款单号(out_request_no)即幂等标识；
                // 不把支付 tradeNo 误存为退款渠道号。
                log.info("支付宝退款受理成功 refundNo={} paymentNo={} fundChange={}",
                        request.refundNo(), request.paymentNo(), result.fundChange());
                return ChannelRefundResult.success(null);
            }
            log.warn("支付宝退款业务失败 refundNo={} code={} message={}",
                    request.refundNo(), result.code(), result.message());
            return ChannelRefundResult.failed(
                    result.code() == null ? "ALIPAY_REFUND_FAILED" : result.code(),
                    result.message());
        } catch (AlipayGatewayOperations.GatewayException e) {
            log.warn("支付宝退款结果未知 refundNo={}: {}", request.refundNo(), e.getMessage());
            return ChannelRefundResult.unknown(e.getMessage());
        }
    }

    @Override
    public ChannelNotification parseNotification(String rawBody) {
        Map<String, String> params = readStringMap(rawBody);

        String paymentNo = params.get("out_trade_no");
        if (isBlank(paymentNo)) {
            throw new BusinessException(TradeErrorCode.CHANNEL_NOTIFICATION_INVALID,
                    "支付宝回调缺少 out_trade_no");
        }
        ChannelResultStatus status = mapTradeStatus(params.get("trade_status"));
        String notificationId = firstNonBlank(
                params.get("notify_id"), params.get("trade_no"), params.get("out_trade_no"));
        String channelTradeNo = params.get("trade_no");
        long amount = yuanToFen(firstNonBlank(params.get("total_amount"), params.get("receipt_amount")));
        String currency = firstNonBlank(params.get("currency"), "CNY");
        Instant occurredAt = parseNotifyTime(firstNonBlank(params.get("gmt_payment"), params.get("notify_time")));

        // 单主体部署：支付宝 APPID 不直接等于平台商户号，统一路由到默认商户凭证；
        // 多主体时在此改为 appId → merchantId 映射。
        return new ChannelNotification(
                notificationId,
                settings.defaultMerchantId,
                paymentNo,
                null,
                channelTradeNo,
                null,
                status,
                amount,
                currency,
                occurredAt);
    }

    @Override
    public void verifyNotification(String rawBody, Map<String, String> headers,
                                   Map<String, String> credentials) {
        Map<String, String> params = readStringMap(rawBody);
        String publicKey = firstNonBlank(
                credentials.get("alipay_public_key"),
                credentials.get("public_key"),
                settings.publicKey);
        if (isBlank(publicKey)) {
            throw new SystemException(TradeErrorCode.SYSTEM_ERROR,
                    "支付宝渠道缺少支付宝公钥（绑定凭证 alipay_public_key 或环境变量 ALIPAY_PUBLIC_KEY），无法验签");
        }
        String signType = firstNonBlank(
                params.get("sign_type"), credentials.get("sign_type"), DEFAULT_SIGN_TYPE);
        try {
            // rsaCheckV1 内部会移除 sign/sign_type 并按支付宝规则拼接待验签内容。
            boolean valid = AlipaySignature.rsaCheckV1(
                    new LinkedHashMap<>(params), publicKey.trim(), "UTF-8", signType.trim());
            if (!valid) {
                throw new BusinessException(TradeErrorCode.SIGNATURE_INVALID,
                        "支付宝回调 RSA2 签名校验失败");
            }
        } catch (AlipayApiException e) {
            throw new BusinessException(TradeErrorCode.SIGNATURE_INVALID,
                    "支付宝回调验签异常: " + e.getMessage());
        }
    }

    private ChannelResultStatus mapTradeStatus(String tradeStatus) {
        if (isBlank(tradeStatus)) {
            throw new BusinessException(TradeErrorCode.CHANNEL_NOTIFICATION_INVALID,
                    "支付宝回调缺少 trade_status");
        }
        return switch (tradeStatus.trim()) {
            case "TRADE_SUCCESS", "TRADE_FINISHED" -> ChannelResultStatus.SUCCESS;
            case "WAIT_BUYER_PAY" -> ChannelResultStatus.PENDING;
            case "TRADE_CLOSED" -> ChannelResultStatus.FAILED;
            default -> ChannelResultStatus.UNKNOWN;
        };
    }

    private AlipayGatewayOperations.Credential credential(Map<String, String> binding) {
        String appId = firstNonBlank(binding.get("app_id"), binding.get("alipay_app_id"), settings.appId);
        String privateKey = firstNonBlank(
                binding.get("private_key"), binding.get("alipay_private_key"), settings.privateKey);
        String publicKey = firstNonBlank(
                binding.get("alipay_public_key"), binding.get("public_key"), settings.publicKey);
        String gatewayUrl = firstNonBlank(binding.get("gateway"), binding.get("alipay_gateway"), settings.gateway);
        String signType = firstNonBlank(binding.get("sign_type"), DEFAULT_SIGN_TYPE);
        String notifyUrl = firstNonBlank(
                binding.get("notify_url"), binding.get("alipay_notify_url"), settings.notifyUrl);

        if (isBlank(appId) || isBlank(privateKey) || isBlank(publicKey)) {
            throw new SystemException(TradeErrorCode.SYSTEM_ERROR,
                    "支付宝渠道缺少凭证：请在商户渠道绑定凭证中配置 app_id/private_key/alipay_public_key，"
                            + "或通过环境变量 ALIPAY_APP_ID/ALIPAY_PRIVATE_KEY/ALIPAY_PUBLIC_KEY 注入");
        }
        return new AlipayGatewayOperations.Credential(
                appId.trim(), privateKey.trim(), publicKey.trim(),
                gatewayUrl.trim(), signType.trim(), notifyUrl);
    }

    private Map<String, String> readStringMap(String rawBody) {
        if (isBlank(rawBody)) {
            throw new BusinessException(TradeErrorCode.CHANNEL_NOTIFICATION_INVALID, "支付宝回调报文为空");
        }
        try {
            JsonNode node = objectMapper.readTree(rawBody);
            if (node == null || !node.isObject()) {
                throw new BusinessException(TradeErrorCode.CHANNEL_NOTIFICATION_INVALID,
                        "支付宝回调报文不是 JSON 对象");
            }
            Map<String, String> map = new LinkedHashMap<>();
            node.fields().forEachRemaining(entry -> {
                JsonNode value = entry.getValue();
                map.put(entry.getKey(), value == null || value.isNull() ? null : value.asText());
            });
            return map;
        } catch (JsonProcessingException e) {
            throw new BusinessException(TradeErrorCode.CHANNEL_NOTIFICATION_INVALID,
                    "支付宝回调报文解析失败");
        }
    }

    private String toJson(Object value) {
        try {
            return objectMapper.writeValueAsString(value);
        } catch (JsonProcessingException e) {
            throw new SystemException(TradeErrorCode.SYSTEM_ERROR, "支付宝支付凭证序列化失败", e);
        }
    }

    /** 支付宝金额单位为元（两位小数），平台内部为分（long）。 */
    static long yuanToFen(String yuan) {
        if (isBlank(yuan)) {
            return 0L;
        }
        return new BigDecimal(yuan.trim())
                .setScale(2, RoundingMode.HALF_UP)
                .movePointRight(2)
                .longValueExact();
    }

    static List<ChannelBillEntry> parseBill(byte[] payload) {
        if (payload == null || payload.length == 0) {
            throw new SystemException(TradeErrorCode.DEPENDENCY_UNAVAILABLE, "支付宝账单内容为空");
        }
        try {
            if (isZip(payload)) {
                List<ChannelBillEntry> entries = new ArrayList<>();
                boolean billFound = false;
                try (ZipInputStream zip = new ZipInputStream(new ByteArrayInputStream(payload))) {
                    ZipEntry entry;
                    while ((entry = zip.getNextEntry()) != null) {
                        if (entry.isDirectory()) {
                            continue;
                        }
                        String text = decodeBill(zip.readAllBytes());
                        if (text.contains("商户订单号") && text.contains("支付宝交易号")
                                && text.contains("订单金额") && text.contains("业务类型")) {
                            entries.addAll(parseBillCsv(text));
                            billFound = true;
                        }
                    }
                }
                if (!billFound) {
                    throw new SystemException(TradeErrorCode.DEPENDENCY_UNAVAILABLE,
                            "支付宝账单 ZIP 中未找到交易明细表头");
                }
                return List.copyOf(entries);
            }
            return parseBillCsv(decodeBill(payload));
        } catch (SystemException e) {
            throw e;
        } catch (IOException | RuntimeException e) {
            throw new SystemException(TradeErrorCode.DEPENDENCY_UNAVAILABLE,
                    "支付宝账单解析失败: " + e.getMessage(), e);
        }
    }

    private static boolean isZip(byte[] payload) {
        return payload.length >= 4 && payload[0] == 'P' && payload[1] == 'K'
                && ((payload[2] == 3 && payload[3] == 4)
                || (payload[2] == 5 && payload[3] == 6)
                || (payload[2] == 7 && payload[3] == 8));
    }

    private static String decodeBill(byte[] bytes) {
        try {
            return StandardCharsets.UTF_8.newDecoder()
                    .onMalformedInput(CodingErrorAction.REPORT)
                    .onUnmappableCharacter(CodingErrorAction.REPORT)
                    .decode(ByteBuffer.wrap(bytes))
                    .toString();
        } catch (CharacterCodingException e) {
            return new String(bytes, Charset.forName("GBK"));
        }
    }

    private static List<ChannelBillEntry> parseBillCsv(String text) {
        List<List<String>> rows = parseCsvRows(text);
        int headerRow = -1;
        int paymentNoColumn = -1;
        int channelTradeNoColumn = -1;
        int amountColumn = -1;
        int businessTypeColumn = -1;
        for (int i = 0; i < rows.size(); i++) {
            List<String> row = rows.get(i);
            int payment = headerColumn(row, "商户订单号");
            int trade = headerColumn(row, "支付宝交易号");
            int amount = headerColumn(row, "订单金额");
            int business = headerColumn(row, "业务类型");
            if (payment >= 0 && trade >= 0 && amount >= 0 && business >= 0) {
                headerRow = i;
                paymentNoColumn = payment;
                channelTradeNoColumn = trade;
                amountColumn = amount;
                businessTypeColumn = business;
                break;
            }
        }
        if (headerRow < 0) {
            throw new SystemException(TradeErrorCode.DEPENDENCY_UNAVAILABLE, "支付宝账单缺少交易明细表头");
        }

        List<ChannelBillEntry> entries = new ArrayList<>();
        int requiredColumns = Math.max(Math.max(paymentNoColumn, channelTradeNoColumn),
                Math.max(amountColumn, businessTypeColumn));
        for (int i = headerRow + 1; i < rows.size(); i++) {
            List<String> row = rows.get(i);
            if (row.isEmpty() || clean(row.get(0)).startsWith("#") || row.stream().allMatch(c -> clean(c).isEmpty())) {
                continue;
            }
            if (row.size() <= requiredColumns) {
                continue;
            }
            if (clean(row.get(businessTypeColumn)).contains("退款")) {
                continue;
            }
            String paymentNo = clean(row.get(paymentNoColumn));
            if (paymentNo.isEmpty()) {
                continue;
            }
            entries.add(new ChannelBillEntry(
                    paymentNo,
                    clean(row.get(channelTradeNoColumn)),
                    yuanToFen(clean(row.get(amountColumn)))));
        }
        return List.copyOf(entries);
    }

    private static int headerColumn(List<String> row, String header) {
        for (int i = 0; i < row.size(); i++) {
            if (clean(row.get(i)).startsWith(header)) {
                return i;
            }
        }
        return -1;
    }

    private static List<List<String>> parseCsvRows(String text) {
        List<List<String>> rows = new ArrayList<>();
        List<String> row = new ArrayList<>();
        StringBuilder cell = new StringBuilder();
        boolean quoted = false;
        for (int i = 0; i < text.length(); i++) {
            char current = text.charAt(i);
            if (quoted) {
                if (current == '"') {
                    if (i + 1 < text.length() && text.charAt(i + 1) == '"') {
                        cell.append('"');
                        i++;
                    } else {
                        quoted = false;
                    }
                } else {
                    cell.append(current);
                }
                continue;
            }
            if (current == '"' && cell.isEmpty()) {
                quoted = true;
            } else if (current == ',') {
                row.add(cell.toString());
                cell.setLength(0);
            } else if (current == '\n' || current == '\r') {
                if (current == '\r' && i + 1 < text.length() && text.charAt(i + 1) == '\n') {
                    i++;
                }
                row.add(cell.toString());
                cell.setLength(0);
                rows.add(row);
                row = new ArrayList<>();
            } else {
                cell.append(current);
            }
        }
        if (quoted) {
            throw new IllegalArgumentException("CSV 存在未闭合引号");
        }
        if (!cell.isEmpty() || !row.isEmpty()) {
            row.add(cell.toString());
            rows.add(row);
        }
        return rows;
    }

    private static String clean(String value) {
        return value == null ? "" : value.replace("\uFEFF", "").trim();
    }

    private Instant parseNotifyTime(String text) {
        if (isBlank(text)) {
            return null;
        }
        try {
            return LocalDateTime.parse(text.trim(), NOTIFY_TIME_FORMATTER)
                    .atZone(ALIPAY_ZONE)
                    .toInstant();
        } catch (DateTimeParseException e) {
            log.debug("支付宝回调时间解析失败: {}", text);
            return null;
        }
    }

    private static String firstNonBlank(String... values) {
        if (values == null) {
            return null;
        }
        for (String value : values) {
            if (!isBlank(value)) {
                return value;
            }
        }
        return null;
    }

    private static boolean isBlank(String value) {
        return value == null || value.isBlank();
    }
}
