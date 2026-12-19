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
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;

/**
 * 对账差异测试：无渠道账单时按本地流水核对，有账单时双向比对并分类差异。
 */
class ReconciliationApplicationServiceTest {

    private static final Clock CLOCK = Clock.fixed(Instant.parse("2026-01-01T12:00:00Z"), ZoneOffset.UTC);
    private static final Instant IN_DAY = Instant.parse("2026-01-01T08:00:00Z");

    @Test
    void countsUnresolvedPaymentsAsMismatchWhenBillUnavailable() {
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
        ReconciliationApplicationService service = service(repository, reconciliation,
                (context, channelCode, bizDate) -> Optional.empty());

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
    void channelBillShouldClassifyAmountAndExistenceDifferences() {
        InMemory.PaymentOrderRepository repository = new InMemory.PaymentOrderRepository();
        repository.insert(succeeded("PAY-OK", 10_000L));
        repository.insert(succeeded("PAY-DIFF", 2_000L));
        repository.insert(succeeded("PAY-LOCAL-ONLY", 3_000L));

        PaymentOrder unknown = payment("PAY-UNKNOWN", 5_000L);
        unknown.markPaying(IN_DAY);
        unknown.markUnknown("请求超时", IN_DAY);
        repository.insert(unknown);

        List<ChannelBillEntry> bill = List.of(
                new ChannelBillEntry("PAY-OK", "T1", 10_000L),
                new ChannelBillEntry("PAY-DIFF", "T2", 1_500L),
                new ChannelBillEntry("PAY-BILL-ONLY", "T3", 4_000L),
                new ChannelBillEntry("PAY-UNKNOWN", "T4", 5_000L));

        RecordingReconciliation reconciliation = new RecordingReconciliation();
        PaymentRecoveryService recoveryService = mock(PaymentRecoveryService.class);
        org.mockito.Mockito.when(recoveryService.compensateNow(anyString(), anyString(), anyString()))
                .thenReturn(true);
        ReconciliationApplicationService service = new ReconciliationApplicationService(
                repository, reconciliation,
                (context, channelCode, bizDate) -> Optional.of(bill),
                recoveryService, new TimeBasedIdGenerator(), CLOCK);

        service.createBatch(new AppContext("APP1", "T1", "TRACE"), "2026-01-01", "MOCK");

        assertThat(reconciliation.matched).isEqualTo(1);
        assertThat(reconciliation.mismatched).isEqualTo(4);
        assertThat(reconciliation.total).isEqualTo(5);
        assertThat(reconciliation.details)
                .anySatisfy(detail -> {
                    assertThat(detail.paymentNo()).isEqualTo("PAY-OK");
                    assertThat(detail.status()).isEqualTo("MATCHED");
                })
                .anySatisfy(detail -> {
                    assertThat(detail.paymentNo()).isEqualTo("PAY-DIFF");
                    assertThat(detail.status()).isEqualTo("AMOUNT_MISMATCH");
                    assertThat(detail.channelAmount()).isEqualTo(1_500L);
                })
                .anySatisfy(detail -> {
                    assertThat(detail.paymentNo()).isEqualTo("PAY-LOCAL-ONLY");
                    assertThat(detail.status()).isEqualTo("MISSING_IN_CHANNEL");
                })
                .anySatisfy(detail -> {
                    assertThat(detail.paymentNo()).isEqualTo("PAY-BILL-ONLY");
                    assertThat(detail.status()).isEqualTo("MISSING_LOCAL");
                    assertThat(detail.channelAmount()).isEqualTo(4_000L);
                })
                .anySatisfy(detail -> {
                    assertThat(detail.paymentNo()).isEqualTo("PAY-UNKNOWN");
                    assertThat(detail.status()).isEqualTo("CHANNEL_CONFIRMED");
                });

        verify(recoveryService).compensateNow("APP1", "T1", "PAY-UNKNOWN");
    }

    private ReconciliationApplicationService service(InMemory.PaymentOrderRepository repository,
                                                     ReconciliationRepository reconciliation,
                                                     ChannelBillProvider billProvider) {
        return new ReconciliationApplicationService(repository, reconciliation, billProvider,
                mock(PaymentRecoveryService.class), new TimeBasedIdGenerator(), CLOCK);
    }

    private PaymentOrder succeeded(String paymentNo, long amount) {
        PaymentOrder payment = payment(paymentNo, amount);
        payment.markPaying(IN_DAY);
        payment.succeed(Money.of(amount, "CNY"), IN_DAY, IN_DAY, "EVT-S-" + paymentNo);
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
        public Optional<BatchRow> findBatch(String appId, String tenantId, String batchNo) {
            return Optional.empty();
        }

        @Override
        public List<DetailRow> listDetails(String batchNo) {
            return List.of();
        }
    }

    private record Detail(String paymentNo, String status, long localAmount, long channelAmount) {
    }
}
