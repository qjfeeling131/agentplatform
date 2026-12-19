package com.acme.trade.payment.application;

import com.acme.trade.payment.domain.model.ClientContext;
import com.acme.trade.payment.domain.model.CreatePaymentSpec;
import com.acme.trade.payment.domain.model.PaymentOrder;
import com.acme.trade.payment.domain.port.ChannelBillEntry;
import com.acme.trade.payment.domain.port.ChannelBillProvider;
import com.acme.trade.payment.domain.port.ReconciliationRepository;
import com.acme.trade.payment.domain.port.ReconciliationRepository.BatchRow;
import com.acme.trade.payment.domain.port.ReconciliationRepository.DetailRow;
import com.acme.trade.payment.support.InMemory;
import com.acme.trade.shared.context.AppContext;
import com.acme.trade.shared.id.TimeBasedIdGenerator;
import com.acme.trade.shared.money.Money;
import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoMoreInteractions;
import static org.mockito.Mockito.when;

/**
 * 对账差异测试：成功流水标记 MATCHED，账期内未确认支付单计入 UNRESOLVED 差异。
 */
class ReconciliationApplicationServiceTest {

    private static final Clock CLOCK = Clock.fixed(Instant.parse("2026-01-01T12:00:00Z"), ZoneOffset.UTC);
    private static final Instant IN_DAY = Instant.parse("2026-01-01T08:00:00Z");

    @Test
    void countsUnresolvedPaymentsAsMismatch() {
        InMemory.PaymentOrderRepository repository = new InMemory.PaymentOrderRepository();

        PaymentOrder succeeded = payment("PAY-OK", 10_000L);
        succeeded.markPaying(IN_DAY);
        succeeded.succeed(Money.of(10_000L, "CNY"), IN_DAY, IN_DAY, "EVT-S");
        repository.insert(succeeded);

        PaymentOrder unknown = payment("PAY-UNKNOWN", 5_000L);
        unknown.markPaying(IN_DAY);
        unknown.markUnknown("请求超时", IN_DAY);
        repository.insert(unknown);

        RecordingReconciliation reconciliation = new RecordingReconciliation();
        ReconciliationApplicationService service = new ReconciliationApplicationService(
                repository, reconciliation, new TimeBasedIdGenerator(), CLOCK);

        service.createBatch(new AppContext("APP1", "T1", "TRACE"), "2026-01-01", "MOCK");

        assertThat(reconciliation.matched).isEqualTo(1);
        assertThat(reconciliation.mismatched).isEqualTo(1);
        assertThat(reconciliation.total).isEqualTo(2);
        assertThat(reconciliation.details)
                .anySatisfy(detail -> {
                    assertThat(detail.paymentNo()).isEqualTo("PAY-OK");
                    assertThat(detail.status()).isEqualTo("MATCHED");
                })
                .anySatisfy(detail -> {
                    assertThat(detail.paymentNo()).isEqualTo("PAY-UNKNOWN");
                    assertThat(detail.status()).isEqualTo("UNRESOLVED");
                    assertThat(detail.channelAmount()).isZero();
                });
    }

    @Test
    void reconcilesChannelAndLocalEntriesInBothDirections() {
        InMemory.PaymentOrderRepository repository = new InMemory.PaymentOrderRepository();
        repository.insert(succeededPayment("PAY-MATCHED", 10_000L));
        repository.insert(succeededPayment("PAY-AMOUNT", 5_000L));
        repository.insert(succeededPayment("PAY-MISSING-CHANNEL", 3_000L));
        repository.insert(unknownPayment("PAY-UNRESOLVED", 2_000L));
        repository.insert(unknownPayment("PAY-CONFIRMED", 7_000L));

        ChannelBillProvider billProvider = (context, channelCode, bizDate) -> Optional.of(List.of(
                new ChannelBillEntry("PAY-MATCHED", "ALI-1", 10_000L),
                new ChannelBillEntry("PAY-AMOUNT", "ALI-2", 5_100L),
                new ChannelBillEntry("PAY-CONFIRMED", "ALI-3", 7_000L),
                new ChannelBillEntry("PAY-MISSING-LOCAL", "ALI-4", 9_000L)));
        PaymentRecoveryService recovery = mock(PaymentRecoveryService.class);
        when(recovery.compensateNow("APP1", "T1", "PAY-CONFIRMED")).thenReturn(true);
        RecordingReconciliation reconciliation = new RecordingReconciliation();
        ReconciliationApplicationService service = new ReconciliationApplicationService(
                repository, reconciliation, new TimeBasedIdGenerator(), CLOCK, billProvider, recovery);

        service.createBatch(new AppContext("APP1", "T1", "TRACE"), "2026-01-01", "MOCK");

        assertThat(reconciliation.total).isEqualTo(6);
        assertThat(reconciliation.matched).isEqualTo(1);
        assertThat(reconciliation.mismatched).isEqualTo(5);
        assertThat(reconciliation.details)
                .extracting(detail -> detail.paymentNo() + ":" + detail.status())
                .containsExactlyInAnyOrder(
                        "PAY-MATCHED:MATCHED",
                        "PAY-AMOUNT:AMOUNT_MISMATCH",
                        "PAY-MISSING-CHANNEL:MISSING_IN_CHANNEL",
                        "PAY-UNRESOLVED:UNRESOLVED",
                        "PAY-CONFIRMED:CHANNEL_CONFIRMED",
                        "PAY-MISSING-LOCAL:MISSING_LOCAL");
        assertThat(reconciliation.details)
                .filteredOn(detail -> detail.paymentNo().equals("PAY-AMOUNT"))
                .singleElement()
                .satisfies(detail -> {
                    assertThat(detail.localAmount()).isEqualTo(5_000L);
                    assertThat(detail.channelAmount()).isEqualTo(5_100L);
                });
        assertThat(reconciliation.details)
                .filteredOn(detail -> detail.paymentNo().equals("PAY-MISSING-LOCAL"))
                .singleElement()
                .satisfies(detail -> assertThat(detail.localAmount()).isZero());
        verify(recovery).compensateNow("APP1", "T1", "PAY-CONFIRMED");
        verifyNoMoreInteractions(recovery);
    }

    private PaymentOrder succeededPayment(String paymentNo, long amount) {
        PaymentOrder payment = payment(paymentNo, amount);
        payment.markPaying(IN_DAY);
        payment.succeed(Money.of(amount, "CNY"), IN_DAY, IN_DAY, "EVT-S-" + paymentNo);
        return payment;
    }

    private PaymentOrder unknownPayment(String paymentNo, long amount) {
        PaymentOrder payment = payment(paymentNo, amount);
        payment.markPaying(IN_DAY);
        payment.markUnknown("请求超时", IN_DAY);
        return payment;
    }

    private PaymentOrder payment(String paymentNo, long amount) {
        return PaymentOrder.create(new CreatePaymentSpec(paymentNo, "ORD1", "APP1", "T1",
                InMemory.MerchantRouteResolver.MERCHANT_ID, "MOCK", "JSAPI", Money.of(amount, "CNY"),
                ClientContext.empty()), IN_DAY, "EVT-C-" + paymentNo);
    }

    private static final class RecordingReconciliation implements ReconciliationRepository {
        private int total;
        private int matched;
        private int mismatched;
        private final List<Detail> details = new ArrayList<>();

        @Override
        public void insertBatch(String batchNo, String appId, String tenantId, String bizDate,
                                String channelCode, Instant createdAt) {
        }

        @Override
        public void finishBatch(String batchNo, int totalCount, int matchedCount,
                                int mismatchedCount, Instant finishedAt) {
            this.total = totalCount;
            this.matched = matchedCount;
            this.mismatched = mismatchedCount;
        }

        @Override
        public void insertDetail(String batchNo, String paymentNo, long localAmount, long channelAmount,
                                 String status, String remark) {
            details.add(new Detail(paymentNo, status, localAmount, channelAmount));
        }

        @Override
        public List<BatchRow> searchBatches(String appId, String tenantId, String bizDate,
                                            String channelCode, int limit, long offset) {
            return List.of();
        }

        @Override
        public long countBatches(String appId, String tenantId, String bizDate, String channelCode) {
            return 0L;
        }

        @Override
        public java.util.Optional<BatchRow> findBatch(String appId, String tenantId, String batchNo) {
            return java.util.Optional.empty();
        }

        @Override
        public List<DetailRow> listDetails(String batchNo) {
            return List.of();
        }
    }

    private record Detail(String paymentNo, String status, long localAmount, long channelAmount) {
    }
}
