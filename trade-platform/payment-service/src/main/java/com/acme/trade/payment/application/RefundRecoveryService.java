package com.acme.trade.payment.application;

import com.acme.trade.payment.domain.model.RefundOrder;
import com.acme.trade.payment.domain.port.ChannelRefundRequest;
import com.acme.trade.payment.domain.port.ChannelRefundResult;
import com.acme.trade.payment.domain.port.ChannelResultStatus;
import com.acme.trade.payment.domain.port.MerchantRoute;
import com.acme.trade.payment.domain.port.MerchantRouteResolver;
import com.acme.trade.payment.domain.port.PaymentChannelPort;
import com.acme.trade.payment.domain.port.RefundOrderRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * 退款异常主动补偿（REF-006）：对长时间停留在 PROCESSING/CREATED 的退款单，
 * 主动向渠道查询退款终态并收敛到 SUCCEEDED/FAILED。
 *
 * <p>设计与 {@link PaymentRecoveryService} 对齐：</p>
 * <ul>
 *   <li>定时扫描 + 运维端点 {@code POST /api/v1/refunds/operations/recover} 共用
 *       {@link #recoverOnce()} 同一 public 方法，保证 e2e 同步确定性；</li>
 *   <li>每条退款单独立 {@link TransactionTemplate} 事务，单条失败不影响其他退款；</li>
 *   <li>成功/失败推进统一走 {@link RefundCompletionService}，与渠道回调完全同一套
 *       金额守恒与事件逻辑，重复执行不会重复累加 {@code payment.refunded_amount}；</li>
 *   <li>PENDING/UNKNOWN 只累加 recovery_attempts，达到阈值打 ERROR 升级，绝不误判失败。</li>
 * </ul>
 */
@Service
public class RefundRecoveryService {

    private static final Logger log = LoggerFactory.getLogger(RefundRecoveryService.class);

    private final RefundOrderRepository refundOrderRepository;
    private final MerchantRouteResolver merchantRouteResolver;
    private final RefundCompletionService refundCompletion;
    private final Clock clock;
    private final long staleAfterSeconds;
    private final int batchSize;
    private final int recoveryMaxAttempts;
    private final boolean recoveryEnabled;
    private final TransactionTemplate transactionTemplate;
    private final Map<String, PaymentChannelPort> channels;

    public RefundRecoveryService(
            RefundOrderRepository refundOrderRepository,
            MerchantRouteResolver merchantRouteResolver,
            RefundCompletionService refundCompletion,
            Clock clock,
            List<PaymentChannelPort> channelAdapters,
            PlatformTransactionManager transactionManager,
            @Value("${trade.payment.refund-stale-after-seconds:60}") long staleAfterSeconds,
            @Value("${trade.payment.refund-recovery-batch-size:50}") int batchSize,
            @Value("${trade.payment.refund-recovery-max-attempts:20}") int recoveryMaxAttempts,
            @Value("${trade.payment.refund-recovery-enabled:true}") boolean recoveryEnabled) {
        this.refundOrderRepository = refundOrderRepository;
        this.merchantRouteResolver = merchantRouteResolver;
        this.refundCompletion = refundCompletion;
        this.clock = clock;
        this.staleAfterSeconds = staleAfterSeconds;
        this.batchSize = batchSize;
        this.recoveryMaxAttempts = recoveryMaxAttempts;
        this.recoveryEnabled = recoveryEnabled;
        this.transactionTemplate = new TransactionTemplate(transactionManager);
        this.channels = channelAdapters.stream()
                .collect(Collectors.toUnmodifiableMap(PaymentChannelPort::channelCode, Function.identity()));
    }

    /**
     * 定时补偿入口；开关关闭时直接跳过。fixedDelay 从上一轮结束后计时，避免任务重叠。
     */
    @Scheduled(fixedDelayString = "${trade.payment.refund-recovery-interval-ms:30000}")
    public void scheduledRecover() {
        if (!recoveryEnabled) {
            return;
        }
        recoverOnce();
    }

    /**
     * 执行一轮退款卡住补偿。定时任务与运维同步端点共用本方法。
     *
     * @return 本轮扫描与收敛计数、扫描到的退款单号（供运维响应与 e2e 断言）
     */
    public RecoverReport recoverOnce() {
        Instant now = clock.instant();
        List<RefundOrder> stuck = refundOrderRepository.listStuckBefore(
                now.minusSeconds(staleAfterSeconds), batchSize);

        int succeeded = 0;
        int failed = 0;
        int pending = 0;
        int errors = 0;
        List<String> refundNos = new ArrayList<>(stuck.size());

        for (RefundOrder refund : stuck) {
            refundNos.add(refund.refundNo());
            Outcome outcome;
            try {
                // 每条退款单独立事务：查单 + 状态推进 + Outbox 同提交，单条异常回滚不影响其他单。
                outcome = transactionTemplate.execute(status -> recoverOne(refund, now));
            } catch (RuntimeException e) {
                log.error("退款主动补偿失败 refundNo={} status={}",
                        refund.refundNo(), refund.status(), e);
                outcome = Outcome.ERROR;
            }
            if (outcome == null) {
                outcome = Outcome.ERROR;
            }
            switch (outcome) {
                case SUCCEEDED -> succeeded++;
                case FAILED -> failed++;
                case PENDING -> pending++;
                case ERROR -> {
                    errors++;
                    pending++;
                }
            }
        }
        if (!stuck.isEmpty()) {
            log.info("退款主动补偿轮次结束 scanned={} succeeded={} failed={} pending={} errors={}",
                    stuck.size(), succeeded, failed, pending, errors);
        }
        return new RecoverReport(stuck.size(), succeeded, failed, pending, errors, List.copyOf(refundNos));
    }

    private Outcome recoverOne(RefundOrder refund, Instant now) {
        PaymentChannelPort channel = channels.get(refund.channelCode());
        if (channel == null) {
            log.warn("退款单渠道未接入，无法主动补偿 refundNo={} channel={}",
                    refund.refundNo(), refund.channelCode());
            return Outcome.PENDING;
        }

        MerchantRoute route = merchantRouteResolver.resolveByMerchant(
                refund.merchantId(), refund.channelCode());
        ChannelRefundRequest query = new ChannelRefundRequest(
                refund.refundNo(),
                refund.paymentNo(),
                null,
                refund.merchantId(),
                refund.channelCode(),
                refund.refundAmount().currency(),
                refund.refundAmount().amount(),
                refund.reason());
        ChannelRefundResult result = channel.queryRefund(query, route.credentials());
        ChannelResultStatus resultStatus = result.status() == null
                ? ChannelResultStatus.UNKNOWN : result.status();

        switch (resultStatus) {
            case SUCCESS -> {
                // 与渠道回调 SUCCESS 完全相同的推进收口（内含已 SUCCEEDED 幂等保护）。
                refundCompletion.completeSuccess(refund, result.channelRefundNo(), now);
                log.info("主动查询确认退款成功 refundNo={} paymentNo={}",
                        refund.refundNo(), refund.paymentNo());
                return Outcome.SUCCEEDED;
            }
            case FAILED -> {
                String reason = "主动查询确认退款失败: "
                        + (result.errorMessage() == null ? result.errorCode() : result.errorMessage());
                refundCompletion.completeFailure(refund, reason, now);
                log.warn("主动查询确认退款失败 refundNo={} code={} message={}",
                        refund.refundNo(), result.errorCode(), result.errorMessage());
                return Outcome.FAILED;
            }
            case PENDING, UNKNOWN -> {
                int attempts = refundOrderRepository.incrementRecoveryAttempts(refund.refundNo(), now);
                if (recoveryMaxAttempts > 0 && attempts >= recoveryMaxAttempts) {
                    // 升级但不改判：退款资金状态以渠道/对账为准，避免误判 FAILED。
                    log.error("REFUND_RECOVERY_ESCALATED 退款单连续查单未决达到阈值，转人工/对账处理 "
                                    + "refundNo={} status={} attempts={} threshold={}",
                            refund.refundNo(), refund.status(), attempts, recoveryMaxAttempts);
                } else {
                    log.debug("退款结果仍未定，保留 {} 待下轮核对 refundNo={} attempts={}",
                            refund.status(), refund.refundNo(), attempts);
                }
                return Outcome.PENDING;
            }
        }
        return Outcome.PENDING;
    }

    private enum Outcome {
        SUCCEEDED, FAILED, PENDING, ERROR
    }

    /**
     * 运维端点同步执行结果，直接序列化为 JSON：
     * {@code {"scanned":n,"succeeded":n,"failed":n,"pending":n,"errors":n,"refundNos":[...]}}。
     */
    public record RecoverReport(int scanned, int succeeded, int failed, int pending,
                                int errors, List<String> refundNos) {
    }
}
