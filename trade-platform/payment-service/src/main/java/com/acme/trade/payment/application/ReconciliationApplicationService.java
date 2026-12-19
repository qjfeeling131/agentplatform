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
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * 支付对账用例。
 *
 * <p>首期落地“批次 + 明细 + 本地流水核对”：成功流水标记 MATCHED，账期内未成功且未关闭的
 * 支付单（UNKNOWN/PAYING/FAILED/CREATED）标记 UNRESOLVED 差异并计入 mismatched，
 * 供渠道账单解析与人工核对；渠道账单文件解析与自动补偿留待接入具体渠道后补齐。</p>
 */
@Service
public class ReconciliationApplicationService {

    private static final Logger log = LoggerFactory.getLogger(ReconciliationApplicationService.class);
    private static final String BATCH_NO_PREFIX = "RCB";

    private final PaymentOrderRepository paymentOrderRepository;
    private final ReconciliationRepository reconciliationRepository;
    private final IdGenerator idGenerator;
    private final Clock clock;
    private final ChannelBillProvider channelBillProvider;
    private final PaymentRecoveryService paymentRecoveryService;

    @Autowired
    public ReconciliationApplicationService(PaymentOrderRepository paymentOrderRepository,
                                            ReconciliationRepository reconciliationRepository,
                                            IdGenerator idGenerator,
                                            Clock clock,
                                            ChannelBillProvider channelBillProvider,
                                            PaymentRecoveryService paymentRecoveryService) {
        this.paymentOrderRepository = paymentOrderRepository;
        this.reconciliationRepository = reconciliationRepository;
        this.idGenerator = idGenerator;
        this.clock = clock;
        this.channelBillProvider = channelBillProvider;
        this.paymentRecoveryService = paymentRecoveryService;
    }

    ReconciliationApplicationService(PaymentOrderRepository paymentOrderRepository,
                                     ReconciliationRepository reconciliationRepository,
                                     IdGenerator idGenerator,
                                     Clock clock) {
        this(paymentOrderRepository, reconciliationRepository, idGenerator, clock,
                (context, channelCode, bizDate) -> Optional.empty(), null);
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

        List<PaymentOrder> payments = paymentOrderRepository.listSucceededBetween(
                context.appId(), context.tenantId(), from, to, channelCode);
        List<PaymentOrder> unresolved = paymentOrderRepository.listUnresolvedBetween(
                context.appId(), context.tenantId(), from, to, channelCode);
        Optional<List<ChannelBillEntry>> channelBill = channelBillProvider.fetchBill(context, channelCode, date);

        int matched = 0;
        int mismatched = 0;
        int total = 0;
        if (channelBill.isEmpty()) {
            for (PaymentOrder payment : payments) {
                reconciliationRepository.insertDetail(batchNo, payment.paymentNo(),
                        payment.amount().amount(), payment.amount().amount(), "MATCHED", "本地流水核对");
                matched++;
                total++;
            }
            for (PaymentOrder payment : unresolved) {
                reconciliationRepository.insertDetail(batchNo, payment.paymentNo(),
                        payment.amount().amount(), 0L, "UNRESOLVED",
                        "本地状态 " + payment.status() + "，待渠道账单核对");
                mismatched++;
                total++;
            }
        } else {
            Map<String, ChannelBillEntry> remainingEntries = new LinkedHashMap<>();
            for (ChannelBillEntry entry : channelBill.get()) {
                remainingEntries.put(entry.paymentNo(), entry);
            }

            for (PaymentOrder payment : payments) {
                ChannelBillEntry entry = remainingEntries.remove(payment.paymentNo());
                long localAmount = payment.amount().amount();
                if (entry == null) {
                    reconciliationRepository.insertDetail(batchNo, payment.paymentNo(),
                            localAmount, 0L, "MISSING_IN_CHANNEL", "本地支付成功，渠道账单无交易");
                    mismatched++;
                } else if (entry.amountFen() != localAmount) {
                    reconciliationRepository.insertDetail(batchNo, payment.paymentNo(),
                            localAmount, entry.amountFen(), "AMOUNT_MISMATCH", "本地与渠道账单金额不一致");
                    mismatched++;
                } else {
                    reconciliationRepository.insertDetail(batchNo, payment.paymentNo(),
                            localAmount, entry.amountFen(), "MATCHED", "渠道账单与本地流水一致");
                    matched++;
                }
                total++;
            }

            for (PaymentOrder payment : unresolved) {
                ChannelBillEntry entry = remainingEntries.remove(payment.paymentNo());
                if (entry == null) {
                    reconciliationRepository.insertDetail(batchNo, payment.paymentNo(),
                            payment.amount().amount(), 0L, "UNRESOLVED",
                            "本地状态 " + payment.status() + "，渠道账单无交易，待核查");
                } else {
                    reconciliationRepository.insertDetail(batchNo, payment.paymentNo(),
                            payment.amount().amount(), entry.amountFen(), "CHANNEL_CONFIRMED",
                            "渠道账单成功，本地状态 " + payment.status() + "，已触发主动补偿");
                    paymentRecoveryService.compensateNow(
                            context.appId(), context.tenantId(), payment.paymentNo());
                }
                mismatched++;
                total++;
            }

            for (ChannelBillEntry entry : remainingEntries.values()) {
                Optional<PaymentOrder> local = paymentOrderRepository.findByPaymentNo(
                        context.appId(), context.tenantId(), entry.paymentNo());
                if (local.isEmpty()) {
                    reconciliationRepository.insertDetail(batchNo, entry.paymentNo(),
                            0L, entry.amountFen(), "MISSING_LOCAL",
                            "渠道账单存在，本地无支付单，渠道交易号 " + entry.channelTradeNo());
                } else {
                    reconciliationRepository.insertDetail(batchNo, entry.paymentNo(),
                            local.get().amount().amount(), entry.amountFen(), "UNRESOLVED",
                            "渠道账单存在，本地状态 " + local.get().status() + "，待核查");
                }
                mismatched++;
                total++;
            }
        }
        reconciliationRepository.finishBatch(batchNo, total, matched, mismatched, now);

        log.info("对账批次处理完成 batchNo={} bizDate={} channel={} total={} matched={} mismatched={}",
                batchNo, date, channelCode, total, matched, mismatched);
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
