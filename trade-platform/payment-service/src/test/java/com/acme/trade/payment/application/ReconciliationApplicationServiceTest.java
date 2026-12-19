package com.acme.trade.payment.application;

import com.acme.trade.payment.domain.model.ClientContext;
import com.acme.trade.payment.domain.model.CreatePaymentSpec;
import com.acme.trade.payment.domain.model.PaymentOrder;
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

import static org.assertj.core.api.Assertions.assertThat;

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
            details.add(new Detail(paymentNo, status, channelAmount));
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

    private record Detail(String paymentNo, String status, long channelAmount) {
    }
}
