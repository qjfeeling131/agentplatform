package com.acme.trade.payment.infrastructure.channel.alipay;

import com.acme.trade.payment.domain.port.ChannelBillEntry;

import java.io.ByteArrayInputStream;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.nio.ByteBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.Charset;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

/**
 * 支付宝对账单解析器。
 *
 * <p>账单文件为 ZIP 包裹的 CSV，前若干行以 {@code #} 开头的汇总行需要跳过；
 * 数据列按表头名称定位，避免依赖固定列序。退款记录（业务类型含“退款”）不计入收款流水。</p>
 */
public final class AlipayBillParser {

    private static final Charset GBK = Charset.forName("GBK");
    private static final String COL_PAYMENT_NO = "商户订单号";
    private static final String COL_TRADE_NO = "支付宝交易号";
    private static final String COL_AMOUNT = "订单金额";
    private static final String COL_BIZ_TYPE = "业务类型";

    private AlipayBillParser() {
    }

    public static List<ChannelBillEntry> parseZip(byte[] zipBytes) {
        for (String csv : readCsvEntries(zipBytes)) {
            List<ChannelBillEntry> entries = parseCsv(csv);
            if (!entries.isEmpty()) {
                return entries;
            }
        }
        // 账单可能没有任何交易，此时也要区分“空账单”与“格式不识别”。
        for (String csv : readCsvEntries(zipBytes)) {
            if (csv.contains(COL_PAYMENT_NO)) {
                return List.of();
            }
        }
        throw new IllegalArgumentException("支付宝账单文件缺少商户订单号列");
    }

    static List<ChannelBillEntry> parseCsv(String csv) {
        List<String> lines = splitLines(csv);
        List<ChannelBillEntry> entries = new ArrayList<>();
        List<String> headers = null;
        int paymentNoIdx = -1;
        int tradeNoIdx = -1;
        int amountIdx = -1;
        int bizTypeIdx = -1;

        for (String line : lines) {
            if (line == null || line.isBlank() || line.startsWith("#")) {
                continue;
            }
            List<String> columns = splitCsvLine(line);
            if (headers == null) {
                if (!columns.contains(COL_PAYMENT_NO)) {
                    // 表头可能带 BOM 或前置空格，继续向下寻找真正的表头行。
                    continue;
                }
                headers = columns;
                paymentNoIdx = headers.indexOf(COL_PAYMENT_NO);
                tradeNoIdx = headers.indexOf(COL_TRADE_NO);
                amountIdx = headers.indexOf(COL_AMOUNT);
                bizTypeIdx = headers.indexOf(COL_BIZ_TYPE);
                continue;
            }
            String paymentNo = valueAt(columns, paymentNoIdx);
            if (paymentNo.isBlank()) {
                continue;
            }
            String bizType = valueAt(columns, bizTypeIdx);
            if (bizType.contains("退款")) {
                continue;
            }
            entries.add(new ChannelBillEntry(
                    paymentNo.trim(),
                    blankToNull(valueAt(columns, tradeNoIdx)),
                    yuanToFen(valueAt(columns, amountIdx))));
        }
        return entries;
    }

    private static List<String> splitLines(String csv) {
        String normalized = csv.replace("\r\n", "\n").replace('\r', '\n');
        return List.of(normalized.split("\n", -1));
    }

    /**
     * 支持双引号包裹与引号内逗号的 CSV 行拆分。
     */
    static List<String> splitCsvLine(String line) {
        List<String> columns = new ArrayList<>();
        StringBuilder current = new StringBuilder();
        boolean quoted = false;
        for (int i = 0; i < line.length(); i++) {
            char c = line.charAt(i);
            if (c == '"') {
                quoted = !quoted;
                continue;
            }
            if (c == ',' && !quoted) {
                columns.add(current.toString());
                current.setLength(0);
                continue;
            }
            current.append(c);
        }
        columns.add(current.toString());
        return columns;
    }

    static long yuanToFen(String yuan) {
        if (yuan == null || yuan.isBlank()) {
            return 0L;
        }
        return new BigDecimal(yuan.trim())
                .setScale(2, RoundingMode.HALF_UP)
                .movePointRight(2)
                .longValueExact();
    }

    private static List<String> readCsvEntries(byte[] zipBytes) {
        List<String> contents = new ArrayList<>();
        try (ZipInputStream zip = new ZipInputStream(new ByteArrayInputStream(zipBytes))) {
            ZipEntry entry;
            while ((entry = zip.getNextEntry()) != null) {
                if (entry.isDirectory() || !entry.getName().toLowerCase().endsWith(".csv")) {
                    continue;
                }
                contents.add(decode(zip.readAllBytes()));
            }
        } catch (Exception e) {
            throw new IllegalArgumentException("支付宝账单 ZIP 解析失败: " + e.getMessage(), e);
        }
        return contents;
    }

    /**
     * 支付宝历史账单为 GBK，新账单可能是 UTF-8；先按 UTF-8 严格解码，失败再回退 GBK。
     */
    static String decode(byte[] bytes) {
        try {
            return StandardCharsets.UTF_8.newDecoder()
                    .onMalformedInput(CodingErrorAction.REPORT)
                    .onUnmappableCharacter(CodingErrorAction.REPORT)
                    .decode(ByteBuffer.wrap(bytes))
                    .toString();
        } catch (CharacterCodingException e) {
            return new String(bytes, GBK);
        }
    }

    private static String valueAt(List<String> columns, int index) {
        if (index < 0 || index >= columns.size()) {
            return "";
        }
        String value = columns.get(index);
        return value == null ? "" : value.trim();
    }

    private static String blankToNull(String value) {
        return value == null || value.isBlank() ? null : value.trim();
    }
}
