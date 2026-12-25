package com.acme.trade.payment.application;

import com.acme.trade.payment.domain.model.PaymentOrder;
import com.acme.trade.payment.domain.model.RefundOrder;
import com.acme.trade.payment.domain.model.RefundStatus;
import com.acme.trade.payment.domain.port.PaymentOrderRepository;
import com.acme.trade.payment.domain.port.RefundOrderRepository;
import com.acme.trade.shared.error.BusinessException;
import com.acme.trade.shared.error.TradeErrorCode;
import com.acme.trade.shared.id.IdGenerator;
import com.acme.trade.shared.outbox.OutboxEventAppender;
import org.springframework.stereotype.Service;

import java.time.Instant;

/**
 * 退款成功/失败状态推进的唯一收口用例。
 *
 * <p>渠道异步回调（{@link ChannelNotificationService}）与退款主动查单补偿
 * （{@link RefundRecoveryService}）必须共用本类，保证：</p>
 * <ol>
 *   <li>支付单 {@code refunded_amount} 只经 {@link PaymentOrder#markRefunded} 累加一次，
 *       重复回调/重复查单在退款单已 SUCCEEDED 时幂等返回，绝不重复累加；</li>
 *   <li>退款成功事件 {@code refund.succeeded} 与支付单事件只在同一处追加 Outbox；</li>
 *   <li>状态机推进（refund.succeed/fail）与仓储更新顺序一致。</li>
 * </ol>
 *
 * <p>本类不开启新事务：调用方（回调的 {@code @Transactional} 或恢复服务的每单
 * TransactionTemplate）负责事务边界。</p>
 */
@Service
public class RefundCompletionService {

    private static final String EVENT_ID_PREFIX = "EVT";

    private final PaymentOrderRepository paymentOrderRepository;
    private final RefundOrderRepository refundOrderRepository;
    private final OutboxEventAppender outboxAppender;
    private final IdGenerator idGenerator;

    public RefundCompletionService(
            PaymentOrderRepository paymentOrderRepository,
            RefundOrderRepository refundOrderRepository,
            OutboxEventAppender outboxAppender,
            IdGenerator idGenerator) {
        this.paymentOrderRepository = paymentOrderRepository;
        this.refundOrderRepository = refundOrderRepository;
        this.outboxAppender = outboxAppender;
        this.idGenerator = idGenerator;
    }

    /**
     * 退款成功的唯一推进入口：支付单累加退款金额 → 退款单 SUCCEEDED → 追加事件。
     *
     * <p>退款单已 SUCCEEDED（重复回调/重复查单）时直接返回，不写库、不追加事件，
     * 从领域状态机层面保证 {@code refunded_amount} 不会重复累加。</p>
     */
    public void completeSuccess(RefundOrder refund, String channelRefundNo, Instant now) {
        if (refund.status() == RefundStatus.SUCCEEDED) {
            return;
        }

        PaymentOrder payment = paymentOrderRepository.findByPaymentNo(refund.paymentNo())
                .orElseThrow(() -> new BusinessException(TradeErrorCode.PAYMENT_NOT_FOUND,
                        "退款单对应的支付单不存在: " + refund.paymentNo()));

        // 金额守恒：markRefunded 内部校验累计退款不得超过支付金额。
        payment.markRefunded(refund.refundAmount(), now);
        paymentOrderRepository.update(payment);
        outboxAppender.appendAll(payment.pullEvents());

        refund.succeed(channelRefundNo, payment.refundedAmount(), now,
                idGenerator.next(EVENT_ID_PREFIX));
        refundOrderRepository.update(refund);
        outboxAppender.appendAll(refund.pullEvents());
    }

    /**
     * 退款明确失败的推进入口（主动查单确认 FAILED 时使用）。
     * 已处于终态（SUCCEEDED/FAILED/CLOSED）的退款单幂等忽略，避免非法状态迁移。
     */
    public void completeFailure(RefundOrder refund, String reason, Instant now) {
        if (refund.status().isTerminal()) {
            return;
        }
        refund.fail(reason, now, idGenerator.next(EVENT_ID_PREFIX));
        refundOrderRepository.update(refund);
        outboxAppender.appendAll(refund.pullEvents());
    }
}
