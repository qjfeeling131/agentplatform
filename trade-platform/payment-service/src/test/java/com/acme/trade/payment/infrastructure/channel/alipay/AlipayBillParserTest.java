package com.acme.trade.payment.infrastructure.channel.alipay;

import com.acme.trade.payment.domain.port.ChannelBillEntry;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayOutputStream;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * 支付宝账单解析：GBK/UTF-8 编码、汇总行跳过、退款行过滤、金额元转分。
 */
class AlipayBillParserTest {

    @Test
    void parsesGbkZipBillAndSkipsSummaryAndRefundRows() throws Exception {
        String csv = "#支付宝业务明细查询\n"
                + "支付宝交易号,商户订单号,业务类型,商品名称,创建时间,完成时间,订单金额\n"
                + "2026010122001,PAY-1,交易,商品A,2026-01-01 10:00:00,2026-01-01 10:00:05,100.00\n"
                + "2026010122002,PAY-2,退款,商品B,2026-01-01 11:00:00,2026-01-01 11:00:05,20.00\n";

        List<ChannelBillEntry> entries = AlipayBillParser.parseZip(
                zip("alipay_bill.csv", csv.getBytes(Charset.forName("GBK"))));

        assertThat(entries).hasSize(1);
        assertThat(entries.get(0).paymentNo()).isEqualTo("PAY-1");
        assertThat(entries.get(0).channelTradeNo()).isEqualTo("2026010122001");
        assertThat(entries.get(0).amountFen()).isEqualTo(10_000L);
    }

    @Test
    void parsesUtf8BillWithQuotedComma() throws Exception {
        String csv = "支付宝交易号,商户订单号,业务类型,商品名称,订单金额\n"
                + "T1,PAY-UTF8,交易,\"商品,含逗号\",12.34\n";

        List<ChannelBillEntry> entries = AlipayBillParser.parseZip(
                zip("alipay_bill.csv", csv.getBytes(StandardCharsets.UTF_8)));

        assertThat(entries).hasSize(1);
        assertThat(entries.get(0).paymentNo()).isEqualTo("PAY-UTF8");
        assertThat(entries.get(0).amountFen()).isEqualTo(1_234L);
    }

    @Test
    void rejectsBillWithoutPaymentNoColumn() throws Exception {
        byte[] zip = zip("alipay_bill.csv", "支付宝交易号,业务类型\nT1,交易\n".getBytes(StandardCharsets.UTF_8));

        assertThatThrownBy(() -> AlipayBillParser.parseZip(zip))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("商户订单号");
    }

    private static byte[] zip(String name, byte[] content) throws Exception {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        try (ZipOutputStream zip = new ZipOutputStream(out)) {
            zip.putNextEntry(new ZipEntry(name));
            zip.write(content);
            zip.closeEntry();
        }
        return out.toByteArray();
    }
}
