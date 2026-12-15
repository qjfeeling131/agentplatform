package com.acme.trade.payment.application;

import com.acme.trade.payment.application.view.ReconciliationBatchView;
import com.acme.trade.payment.domain.model.PaymentOrder;
import com.acme.trade.payment.domain.port.PaymentOrderRepository;
import com.acme.trade.payment.domain.port.ReconciliationRepository;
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
import java.util.List;

/**
 * 支付对账用例。
 *
 * <p>首期落地“批次 + 明细 + 本地流水核对”骨架：把指定账期的本地成功支付流水写入对账明细并标记 MATCHED，
 * 渠道账单文件解析、差异挂账与补偿任务留待接入具体渠道后补齐。</p>
 */
@Service
public class ReconciliationApplicationService {

    private static final Logger log = LoggerFactory.getLogger(ReconciliationApplicationService.class);
    private static final String BATCH_NO_PREFIX = "RCB";

    private final PaymentOrderRepository paymentOrderRepository;
    private final ReconciliationRepository reconciliationRepository;
    private final IdGenerator idGenerator;
    private final Clock clock;

    public ReconciliationApplicationService(PaymentOrderRepository paymentOrderRepository,
                                            ReconciliationRepository reconciliationRepository,
                                            IdGenerator idGenerator,
                                            Clock clock) {
        this.paymentOrderRepository = paymentOrderRepository;
        this.reconciliationRepository = reconciliationRepository;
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

        List<PaymentOrder> payments = paymentOrderRepository.listSucceededBetween(
                context.appId(), context.tenantId(), from, to, channelCode);

        int matched = 0;
        for (PaymentOrder payment : payments) {
            reconciliationRepository.insertDetail(batchNo, payment.paymentNo(),
                    payment.amount().amount(), payment.amount().amount(), "MATCHED", "本地流水核对");
            matched++;
        }
        int mismatched = 0;
        reconciliationRepository.finishBatch(batchNo, payments.size(), matched, mismatched, now);

        log.info("对账批次处理完成 batchNo={} bizDate={} channel={} total={} matched={}",
                batchNo, date, channelCode, payments.size(), matched);
        return new ReconciliationBatchView(batchNo, date.toString(), channelCode,
                payments.size(), matched, mismatched, now);
    }
}
