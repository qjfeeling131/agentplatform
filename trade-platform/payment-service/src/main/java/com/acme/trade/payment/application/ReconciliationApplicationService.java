package com.acme.trade.payment.application;

import com.acme.trade.payment.application.view.PageView;
import com.acme.trade.payment.application.view.ReconciliationBatchDetailView;
import com.acme.trade.payment.application.view.ReconciliationBatchView;
import com.acme.trade.payment.application.view.ReconciliationDetailView;
import com.acme.trade.payment.domain.model.PaymentOrder;
import com.acme.trade.payment.domain.port.ChannelBillEntry;
import com.acme.trade.payment.domain.port.ChannelBillProvider;
import com.acme.trade.payment.domain.port.PaymentOrderRepository;
import com.acme.trade.payment.domain.port.ReconciliationRepository;
import com.acme.trade.payment.domain.port.ReconciliationRepository.BatchRow;
import com.acme.trade.payment.domain.port.ReconciliationRepository.DetailRow;
import com.acme.trade.shared.context.AppContext;
import com.acme.trade.shared.error.BusinessException;
import com.acme.trade.shared.error.TradeErrorCode;
import com.acme.trade.shared.id.IdGenerator;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * 支付对账用例。
 *
 * <p>账期内的渠道账单与本地流水双向核对：</p>
 * <ul>
 *   <li>本地成功 + 渠道账单金额一致 → MATCHED；</li>
 *   <li>本地成功 + 金额不一致 → AMOUNT_MISMATCH；</li>
 *   <li>本地成功 + 渠道账单无此交易 → MISSING_IN_CHANNEL；</li>
 *   <li>渠道账单有 + 本地无支付单 → MISSING_LOCAL；</li>
 *   <li>本地未终态 + 渠道账单确认成功 → CHANNEL_CONFIRMED，并立即触发主动查询补偿。</li>
 * </ul>
 *
 * <p>渠道未提供账单能力或凭证不可用时，退化为本地流水核对，差异明细中会明确标注核对来源。</p>
 */
@Service
public class ReconciliationApplicationService {

    private static final Logger log = LoggerFactory.getLogger(ReconciliationApplicationService.class);
    private static final String BATCH_NO_PREFIX = "RCB";

    private final PaymentOrderRepository paymentOrderRepository;
    private final ReconciliationRepository reconciliationRepository;
    private final ChannelBillProvider channelBillProvider;
    private final PaymentRecoveryService paymentRecoveryService;
    private final IdGenerator idGenerator;
    private final Clock clock;

    public ReconciliationApplicationService(PaymentOrderRepository paymentOrderRepository,
                                            ReconciliationRepository reconciliationRepository,
                                            ChannelBillProvider channelBillProvider,
                                            PaymentRecoveryService paymentRecoveryService,
                                            IdGenerator idGenerator,
                                            Clock clock) {
        this.paymentOrderRepository = paymentOrderRepository;
        this.reconciliationRepository = reconciliationRepository;
        this.channelBillProvider = channelBillProvider;
        this.paymentRecoveryService = paymentRecoveryService;
        this.idGenerator = idGenerator;
        this.clock = clock;
    }

    @Transactional
    public ReconciliationBatchView createBatch(AppContext context, String bizDate, String channelCode) {
        LocalDate date;
        try {
            date = LocalDate.parse(bizDate);
        } catch (RuntimeException e) {
            throw new BusinessException(TradeErrorCode.VALIDATION_ERROR, "bizDate 必须是 yyyy-MM-dd 格式: " + bizDate);
        }
        Instant from = date.atStartOfDay(ZoneOffset.UTC).toInstant();
        Instant to = date.plusDays(1).atStartOfDay(ZoneOffset.UTC).toInstant();
        Instant now = clock.instant();

        String batchNo = idGenerator.next(BATCH_NO_PREFIX);
        reconciliationRepository.insertBatch(batchNo, context.appId(), context.tenantId(),
                date.toString(), channelCode, now);

        Optional<List<ChannelBillEntry>> bill = channelBillProvider.fetch(context, channelCode, date);
        Map<String, ChannelBillEntry> billByPaymentNo = bill
                .map(entries -> entries.stream().collect(Collectors.toMap(
                        ChannelBillEntry::paymentNo, Function.identity(), (left, right) -> left)))
                .orElseGet(Map::of);

        List<PaymentOrder> payments = paymentOrderRepository.listSucceededBetween(
                context.appId(), context.tenantId(), from, to, channelCode);
        List<PaymentOrder> unresolved = paymentOrderRepository.listUnresolvedBetween(
                context.appId(), context.tenantId(), from, to, channelCode);
        Set<String> unresolvedNos = unresolved.stream()
                .map(PaymentOrder::paymentNo)
                .collect(Collectors.toCollection(HashSet::new));

        int matched = 0;
        int mismatched = 0;
        for (PaymentOrder payment : payments) {
            long localAmount = payment.amount().amount();
            ChannelBillEntry billEntry = billByPaymentNo.get(payment.paymentNo());
            if (billEntry == null) {
                if (bill.isEmpty()) {
                    reconciliationRepository.insertDetail(batchNo, payment.paymentNo(),
                            localAmount, localAmount, "MATCHED", "本地流水核对");
                    matched++;
                } else {
                    reconciliationRepository.insertDetail(batchNo, payment.paymentNo(),
                            localAmount, 0L, "MISSING_IN_CHANNEL", "渠道账单无此交易");
                    mismatched++;
                }
                continue;
            }
            if (billEntry.amountFen() != localAmount) {
                reconciliationRepository.insertDetail(batchNo, payment.paymentNo(),
                        localAmount, billEntry.amountFen(), "AMOUNT_MISMATCH", "本地与渠道金额不一致");
                mismatched++;
            } else {
                reconciliationRepository.insertDetail(batchNo, payment.paymentNo(),
                        localAmount, localAmount, "MATCHED", "渠道账单核对");
                matched++;
            }
        }

        // 渠道账单存在但本地没有对应支付单：可能来自其他系统直连渠道，必须挂账人工核查。
        for (ChannelBillEntry entry : billByPaymentNo.values()) {
            if (unresolvedNos.contains(entry.paymentNo())) {
                continue;
            }
            boolean localSucceeded = payments.stream()
                    .anyMatch(payment -> payment.paymentNo().equals(entry.paymentNo()));
            if (localSucceeded) {
                continue;
            }
            reconciliationRepository.insertDetail(batchNo, entry.paymentNo(),
                    0L, entry.amountFen(), "MISSING_LOCAL", "渠道账单有交易、本地无支付单");
            mismatched++;
        }

        for (PaymentOrder payment : unresolved) {
            long localAmount = payment.amount().amount();
            ChannelBillEntry billEntry = billByPaymentNo.get(payment.paymentNo());
            if (billEntry != null) {
                reconciliationRepository.insertDetail(batchNo, payment.paymentNo(),
                        localAmount, billEntry.amountFen(), "CHANNEL_CONFIRMED",
                        "渠道账单确认成功，已触发主动补偿");
                mismatched++;
                boolean compensated = paymentRecoveryService.compensateNow(
                        context.appId(), context.tenantId(), payment.paymentNo());
                log.info("渠道账单确认成功，触发主动补偿 paymentNo={} compensated={}",
                        payment.paymentNo(), compensated);
            } else {
                reconciliationRepository.insertDetail(batchNo, payment.paymentNo(),
                        localAmount, 0L, "UNRESOLVED",
                        "本地状态 " + payment.status() + "，待渠道账单或人工核对");
                mismatched++;
            }
        }

        int total = matched + mismatched;
        reconciliationRepository.finishBatch(batchNo, total, matched, mismatched, now);

        log.info("对账批次处理完成 batchNo={} bizDate={} channel={} billAvailable={} total={} matched={} mismatched={}",
                batchNo, date, channelCode, bill.isPresent(), total, matched, mismatched);
        return new ReconciliationBatchView(batchNo, date.toString(), channelCode,
                total, matched, mismatched, now);
    }

    /**
     * 对账批次分页查询。appId/tenantId 强制取上下文；page 从 0 开始，size 收敛到 [1,100]。
     */
    @Transactional(readOnly = true)
    public PageView<ReconciliationBatchView> listBatches(AppContext context, int page, int size,
                                                         String bizDate, String channelCode) {
        int normalizedPage = Math.max(page, 0);
        int normalizedSize = Math.min(Math.max(size, 1), 100);
        String normalizedBizDate = blankToNull(bizDate);
        String normalizedChannel = blankToNull(channelCode);
        long total = reconciliationRepository.countBatches(
                context.appId(), context.tenantId(), normalizedBizDate, normalizedChannel);
        List<ReconciliationBatchView> items = reconciliationRepository
                .searchBatches(context.appId(), context.tenantId(), normalizedBizDate, normalizedChannel,
                        normalizedSize, (long) normalizedPage * normalizedSize)
                .stream()
                .map(ReconciliationApplicationService::toBatchView)
                .toList();
        return new PageView<>(items, normalizedPage, normalizedSize, total);
    }

    /**
     * 查询批次详情（含明细）。批次不存在或不属于当前上下文时抛 NOT_FOUND。
     */
    @Transactional(readOnly = true)
    public ReconciliationBatchDetailView getBatchDetail(AppContext context, String batchNo) {
        BatchRow batch = reconciliationRepository.findBatch(context.appId(), context.tenantId(), batchNo)
                .orElseThrow(() -> new BusinessException(TradeErrorCode.NOT_FOUND,
                        "对账批次不存在: " + batchNo));
        List<ReconciliationDetailView> details = reconciliationRepository.listDetails(batchNo).stream()
                .map(ReconciliationApplicationService::toDetailView)
                .toList();
        return new ReconciliationBatchDetailView(
                batch.batchNo(), batch.bizDate(), batch.channelCode(),
                batch.totalCount(), batch.matchedCount(), batch.mismatchedCount(),
                batch.createdAt(), details);
    }

    private static ReconciliationBatchView toBatchView(BatchRow row) {
        return new ReconciliationBatchView(row.batchNo(), row.bizDate(), row.channelCode(),
                row.totalCount(), row.matchedCount(), row.mismatchedCount(), row.createdAt());
    }

    private static ReconciliationDetailView toDetailView(DetailRow row) {
        return new ReconciliationDetailView(row.batchNo(), row.paymentNo(), row.localAmount(),
                row.channelAmount(), row.diffType(), row.remark(), row.createdAt());
    }

    private String blankToNull(String value) {
        return value == null || value.isBlank() ? null : value.trim();
    }
}
