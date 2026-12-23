package com.acme.trade.payment.application;

import com.acme.trade.payment.application.command.CreateRefundCommand;
import com.acme.trade.payment.application.view.PageView;
import com.acme.trade.payment.application.view.RefundView;
import com.acme.trade.payment.domain.model.CreateRefundSpec;
import com.acme.trade.payment.domain.model.PaymentAttempt;
import com.acme.trade.payment.domain.model.PaymentOrder;
import com.acme.trade.payment.domain.model.PaymentStatus;
import com.acme.trade.payment.domain.model.RefundOrder;
import com.acme.trade.payment.domain.model.RefundStatus;
import com.acme.trade.payment.domain.port.ChannelRefundRequest;
import com.acme.trade.payment.domain.port.ChannelRefundResult;
import com.acme.trade.payment.domain.port.MerchantRoute;
import com.acme.trade.payment.domain.port.MerchantRouteResolver;
import com.acme.trade.payment.domain.port.PaymentAttemptRepository;
import com.acme.trade.payment.domain.port.PaymentChannelPort;
import com.acme.trade.payment.domain.port.PaymentOrderRepository;
import com.acme.trade.payment.domain.port.RefundOrderRepository;
import com.acme.trade.payment.domain.port.RefundOrderRepository.RefundSearchFilter;
import com.acme.trade.shared.context.AppContext;
import com.acme.trade.shared.error.BusinessException;
import com.acme.trade.shared.error.TradeErrorCode;
import com.acme.trade.shared.id.IdGenerator;
import com.acme.trade.shared.idempotency.IdempotencyRecord;
import com.acme.trade.shared.idempotency.IdempotencyStore;
import com.acme.trade.shared.money.Money;
import com.acme.trade.shared.outbox.OutboxEventAppender;
import com.acme.trade.shared.util.Hashing;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * 退款用例编排：支持全额与部分退款，累计退款金额由支付单约束。
 */
@Service
public class RefundApplicationService {

    private static final Logger log = LoggerFactory.getLogger(RefundApplicationService.class);

    private static final String SCOPE_CREATE = "REFUND_CREATE";
    private static final String SCOPE_AUTO_COMPENSATION = "AUTO_REFUND";
    private static final String REFUND_NO_PREFIX = "REF";
    private static final String AUTO_REFUND_NO_PREFIX = "RFC";
    private static final String EVENT_ID_PREFIX = "EVT";

    private final PaymentOrderRepository paymentOrderRepository;
    private final PaymentAttemptRepository paymentAttemptRepository;
    private final RefundOrderRepository refundOrderRepository;
    private final MerchantRouteResolver merchantRouteResolver;
    private final IdempotencyStore idempotencyStore;
    private final OutboxEventAppender outboxAppender;
    private final IdGenerator idGenerator;
    private final Clock clock;
    private final Map<String, PaymentChannelPort> channels;

    public RefundApplicationService(
            PaymentOrderRepository paymentOrderRepository,
            PaymentAttemptRepository paymentAttemptRepository,
            RefundOrderRepository refundOrderRepository,
            MerchantRouteResolver merchantRouteResolver,
            IdempotencyStore idempotencyStore,
            OutboxEventAppender outboxAppender,
            IdGenerator idGenerator,
            Clock clock,
            List<PaymentChannelPort> channelAdapters) {
        this.paymentOrderRepository = paymentOrderRepository;
        this.paymentAttemptRepository = paymentAttemptRepository;
        this.refundOrderRepository = refundOrderRepository;
        this.merchantRouteResolver = merchantRouteResolver;
        this.idempotencyStore = idempotencyStore;
        this.outboxAppender = outboxAppender;
        this.idGenerator = idGenerator;
        this.clock = clock;
        this.channels = channelAdapters.stream()
                .collect(Collectors.toUnmodifiableMap(PaymentChannelPort::channelCode, Function.identity()));
    }

    @Transactional
    public RefundView createRefund(AppContext context, CreateRefundCommand command, String idempotencyKey) {
        Instant now = clock.instant();
        String requestHash = requestHash(command);

        Optional<IdempotencyRecord> existing =
                idempotencyStore.find(SCOPE_CREATE, context.appId(), context.tenantId(), idempotencyKey);
        if (existing.isPresent()) {
            IdempotencyRecord record = existing.get();
            if (!record.requestHash().equals(requestHash)) {
                throw new BusinessException(TradeErrorCode.IDEMPOTENCY_KEY_REUSED,
                        "幂等键 " + record.idempotencyKey() + " 已用于不同内容的请求");
            }
            return RefundView.from(requireRefund(context, record.resourceNo()));
        }

        // 行锁读取支付单：并发退款必须先串行化，再基于最新已退金额校验可退余额。
        PaymentOrder payment = paymentOrderRepository
                .lockByPaymentNo(context.appId(), context.tenantId(), command.paymentNo())
                .orElseThrow(() -> new BusinessException(TradeErrorCode.PAYMENT_NOT_FOUND,
                        "支付单不存在: " + command.paymentNo()));

        if (payment.status() != PaymentStatus.SUCCEEDED) {
            throw new BusinessException(TradeErrorCode.REFUND_STATE_CONFLICT,
                    "支付单当前状态 " + payment.status() + " 不允许退款");
        }
        if (command.refundAmount() <= 0) {
            throw new BusinessException(TradeErrorCode.VALIDATION_ERROR, "退款金额必须大于 0");
        }
        Money refundAmount = Money.of(command.refundAmount(), payment.amount().currency());
        if (refundAmount.isGreaterThan(payment.refundableAmount())) {
            throw new BusinessException(TradeErrorCode.REFUND_AMOUNT_EXCEEDED,
                    "退款金额 %d 超过可退金额 %d"
                            .formatted(refundAmount.amount(), payment.refundableAmount().amount()));
        }

        CreateRefundSpec spec = new CreateRefundSpec(
                idGenerator.next(REFUND_NO_PREFIX),
                payment.paymentNo(),
                payment.orderNo(),
                context.appId(),
                context.tenantId(),
                payment.merchantId(),
                payment.channelCode(),
                refundAmount,
                command.reason());

        RefundOrder refund = RefundOrder.create(spec, now);
        refundOrderRepository.insert(refund);
        idempotencyStore.save(new IdempotencyRecord(SCOPE_CREATE, context.appId(), context.tenantId(),
                idempotencyKey, requestHash, refund.refundNo(), now));

        refund.markProcessing(now, idGenerator.next(EVENT_ID_PREFIX));

        PaymentChannelPort channel = requireChannel(payment.channelCode());
        MerchantRoute route = merchantRouteResolver.resolveByMerchant(payment.merchantId(), payment.channelCode());
        String channelTradeNo = paymentAttemptRepository.findLatestByPaymentNo(payment.paymentNo())
                .map(PaymentAttempt::channelTradeNo)
                .orElse(null);

        ChannelRefundResult result = channel.refund(new ChannelRefundRequest(
                refund.refundNo(),
                payment.paymentNo(),
                channelTradeNo,
                payment.merchantId(),
                payment.channelCode(),
                refundAmount.currency(),
                refundAmount.amount(),
                command.reason()), route.credentials());

        switch (result.status()) {
            case SUCCESS -> {
                payment.markRefunded(refundAmount, now);
                paymentOrderRepository.update(payment);
                outboxAppender.appendAll(payment.pullEvents());
                refund.succeed(result.channelRefundNo(), payment.refundedAmount(), now,
                        idGenerator.next(EVENT_ID_PREFIX));
                log.info("退款成功 refundNo={} paymentNo={} amount={}",
                        refund.refundNo(), payment.paymentNo(), refundAmount.amount());
            }
            case FAILED -> {
                refund.fail(result.errorMessage(), now, idGenerator.next(EVENT_ID_PREFIX));
                log.warn("退款失败 refundNo={} code={} message={}",
                        refund.refundNo(), result.errorCode(), result.errorMessage());
            }
            case PENDING, UNKNOWN -> log.warn("退款结果未定，等待渠道回调或对账 refundNo={} status={}",
                    refund.refundNo(), result.status());
        }

        refundOrderRepository.update(refund);
        outboxAppender.appendAll(refund.pullEvents());

        return RefundView.from(refund);
    }

    @Transactional(readOnly = true)
    public RefundView getRefund(AppContext context, String refundNo) {
        return RefundView.from(requireRefund(context, refundNo));
    }

    /**
     * 取消/支付竞争自动补偿退款（V1.1）：对同一支付单的多个触发源（order.cancelled/closed、
     * order.compensation.requested）收敛为<b>同一笔确定性全额退款</b>。
     *
     * <p>三重防重：</p>
     * <ol>
     *   <li>消费侧 inbox 唯一键 (consumer_name, event_id) 拦截同一事件重复投递；</li>
     *   <li>AUTO_REFUND 幂等作用域以 paymentNo 为键，让不同事件类型的触发收敛到同一资源；</li>
     *   <li>确定性退款单号 {@code RFC-<paymentNo>} 的唯一约束 + 支付单可退余额状态机兜底。</li>
     * </ol>
     */
    @Transactional
    public RefundView createAutoCompensationRefund(AppContext context, String paymentNo, String reason) {
        Instant now = clock.instant();
        // 稳定摘要只与支付单绑定：不同触发事件携带的 reason 文案不同也必须命中同一幂等记录。
        String stableRequestHash = Hashing.sha256Hex(SCOPE_AUTO_COMPENSATION + "|" + paymentNo);

        Optional<IdempotencyRecord> existing = idempotencyStore.find(
                SCOPE_AUTO_COMPENSATION, context.appId(), context.tenantId(), paymentNo);
        if (existing.isPresent()) {
            return RefundView.from(requireRefund(context, existing.get().resourceNo()));
        }

        // 行锁串行化同一支付单的并发补偿与人工退款。
        PaymentOrder payment = paymentOrderRepository
                .lockByPaymentNo(context.appId(), context.tenantId(), paymentNo)
                .orElseThrow(() -> new BusinessException(TradeErrorCode.PAYMENT_NOT_FOUND,
                        "自动补偿失败，支付单不存在: " + paymentNo));

        if (payment.status() != PaymentStatus.SUCCEEDED) {
            throw new BusinessException(TradeErrorCode.REFUND_STATE_CONFLICT,
                    "支付单当前状态 " + payment.status() + " 不允许自动补偿退款: " + paymentNo);
        }

        String deterministicRefundNo = AUTO_REFUND_NO_PREFIX + "-" + paymentNo;
        Optional<RefundOrder> deterministic = refundOrderRepository.findByRefundNo(
                context.appId(), context.tenantId(), deterministicRefundNo);
        if (deterministic.isPresent()) {
            // RFC 单号已存在（例如幂等记录缺失的重入）：补记幂等台账后直接返回，绝不建第二笔。
            idempotencyStore.save(new IdempotencyRecord(SCOPE_AUTO_COMPENSATION, context.appId(),
                    context.tenantId(), paymentNo, stableRequestHash, deterministicRefundNo, now));
            return RefundView.from(deterministic.get());
        }

        Money refundAmount = payment.refundableAmount();
        if (!refundAmount.isPositive()) {
            throw new BusinessException(TradeErrorCode.REFUND_AMOUNT_EXCEEDED,
                    "支付单已无可用退款金额，无需自动补偿: " + paymentNo);
        }
        String safeReason = (reason == null || reason.isBlank())
                ? "订单取消/关闭与支付成功竞争，系统自动全额退款"
                : reason;

        CreateRefundSpec spec = new CreateRefundSpec(
                deterministicRefundNo,
                payment.paymentNo(),
                payment.orderNo(),
                context.appId(),
                context.tenantId(),
                payment.merchantId(),
                payment.channelCode(),
                refundAmount,
                safeReason);

        RefundOrder refund = RefundOrder.create(spec, now);
        refundOrderRepository.insert(refund);
        idempotencyStore.save(new IdempotencyRecord(SCOPE_AUTO_COMPENSATION, context.appId(),
                context.tenantId(), paymentNo, stableRequestHash, refund.refundNo(), now));

        refund.markProcessing(now, idGenerator.next(EVENT_ID_PREFIX));

        PaymentChannelPort channel = requireChannel(payment.channelCode());
        MerchantRoute route = merchantRouteResolver.resolveByMerchant(payment.merchantId(), payment.channelCode());
        String channelTradeNo = paymentAttemptRepository.findLatestByPaymentNo(payment.paymentNo())
                .map(PaymentAttempt::channelTradeNo)
                .orElse(null);

        ChannelRefundResult result = channel.refund(new ChannelRefundRequest(
                refund.refundNo(),
                payment.paymentNo(),
                channelTradeNo,
                payment.merchantId(),
                payment.channelCode(),
                refundAmount.currency(),
                refundAmount.amount(),
                safeReason), route.credentials());

        switch (result.status()) {
            case SUCCESS -> {
                payment.markRefunded(refundAmount, now);
                paymentOrderRepository.update(payment);
                outboxAppender.appendAll(payment.pullEvents());
                refund.succeed(result.channelRefundNo(), payment.refundedAmount(), now,
                        idGenerator.next(EVENT_ID_PREFIX));
                log.info("竞争自动补偿退款成功 refundNo={} paymentNo={} amount={}",
                        refund.refundNo(), payment.paymentNo(), refundAmount.amount());
            }
            case FAILED -> {
                refund.fail(result.errorMessage(), now, idGenerator.next(EVENT_ID_PREFIX));
                log.warn("竞争自动补偿退款失败 refundNo={} code={} message={}",
                        refund.refundNo(), result.errorCode(), result.errorMessage());
            }
            case PENDING, UNKNOWN -> log.warn("竞争自动补偿退款结果未定，等待渠道回调或对账 refundNo={} status={}",
                    refund.refundNo(), result.status());
        }

        refundOrderRepository.update(refund);
        outboxAppender.appendAll(refund.pullEvents());

        return RefundView.from(refund);
    }

    /**
     * 后台退款单分页查询。appId/tenantId 强制取上下文；page 从 0 开始，size 收敛到 [1,100]。
     */
    @Transactional(readOnly = true)
    public PageView<RefundView> searchRefunds(AppContext context, int page, int size,
                                              String refundNo, String paymentNo, String orderNo,
                                              String status, Instant from, Instant to) {
        int normalizedPage = Math.max(page, 0);
        int normalizedSize = Math.min(Math.max(size, 1), 100);
        RefundSearchFilter filter = new RefundSearchFilter(
                context.appId(), context.tenantId(),
                blankToNull(refundNo), blankToNull(paymentNo), blankToNull(orderNo),
                parseRefundStatus(status), from, to);
        long total = refundOrderRepository.countSearch(filter);
        List<RefundView> items = refundOrderRepository
                .search(filter, normalizedSize, (long) normalizedPage * normalizedSize)
                .stream()
                .map(RefundView::from)
                .toList();
        return new PageView<>(items, normalizedPage, normalizedSize, total);
    }

    private RefundStatus parseRefundStatus(String status) {
        if (status == null || status.isBlank()) {
            return null;
        }
        try {
            return RefundStatus.valueOf(status.trim().toUpperCase());
        } catch (IllegalArgumentException e) {
            throw new BusinessException(TradeErrorCode.VALIDATION_ERROR, "非法退款状态: " + status);
        }
    }

    private String blankToNull(String value) {
        return value == null || value.isBlank() ? null : value.trim();
    }

    @Transactional(readOnly = true)
    public String getRefundStatus(AppContext context, String refundNo) {
        return requireRefund(context, refundNo).status().name();
    }

    private RefundOrder requireRefund(AppContext context, String refundNo) {
        return refundOrderRepository.findByRefundNo(context.appId(), context.tenantId(), refundNo)
                .orElseThrow(() -> new BusinessException(TradeErrorCode.REFUND_NOT_FOUND, "退款单不存在: " + refundNo));
    }

    private PaymentChannelPort requireChannel(String channelCode) {
        PaymentChannelPort channel = channels.get(channelCode);
        if (channel == null) {
            throw new BusinessException(TradeErrorCode.PAYMENT_CHANNEL_UNSUPPORTED,
                    "不支持的支付渠道: " + channelCode);
        }
        return channel;
    }

    private String requestHash(CreateRefundCommand command) {
        return Hashing.sha256Hex(command.paymentNo() + "|" + command.refundAmount() + "|" + command.reason());
    }
}
