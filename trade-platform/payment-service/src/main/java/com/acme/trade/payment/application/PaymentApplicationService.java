package com.acme.trade.payment.application;

import com.acme.trade.payment.application.command.ClosePaymentCommand;
import com.acme.trade.payment.application.command.CreatePaymentCommand;
import com.acme.trade.payment.application.command.PayCommand;
import com.acme.trade.payment.application.view.PayResultView;
import com.acme.trade.payment.application.view.PageView;
import com.acme.trade.payment.application.view.PaymentStatusView;
import com.acme.trade.payment.application.view.PaymentView;
import com.acme.trade.payment.domain.model.ClientContext;
import com.acme.trade.payment.domain.model.CreatePaymentSpec;
import com.acme.trade.payment.domain.model.PaymentAttempt;
import com.acme.trade.payment.domain.model.PaymentOrder;
import com.acme.trade.payment.domain.model.PaymentStatus;
import com.acme.trade.payment.domain.port.ChannelPayRequest;
import com.acme.trade.payment.domain.port.ChannelPayResult;
import com.acme.trade.payment.domain.port.MerchantRoute;
import com.acme.trade.payment.domain.port.MerchantRouteResolver;
import com.acme.trade.payment.domain.port.OrderCenterPort;
import com.acme.trade.payment.domain.port.OrderSnapshot;
import com.acme.trade.payment.domain.port.PaymentAttemptRepository;
import com.acme.trade.payment.domain.port.PaymentChannelPort;
import com.acme.trade.payment.domain.port.PaymentOrderRepository;
import com.acme.trade.payment.domain.port.PaymentOrderRepository.PaymentSearchFilter;
import com.acme.trade.shared.context.AppContext;
import com.acme.trade.shared.error.BusinessException;
import com.acme.trade.shared.error.DuplicateResourceException;
import com.acme.trade.shared.error.SystemException;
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
 * 支付用例编排。
 *
 * <p>金额一律以订单中心核验结果为准；商户主体由服务端路由策略确定；客户端传入的金额被忽略。</p>
 */
@Service
public class PaymentApplicationService {

    private static final Logger log = LoggerFactory.getLogger(PaymentApplicationService.class);

    private static final String SCOPE_CREATE = "PAYMENT_CREATE";
    private static final String PAYMENT_NO_PREFIX = "PAY";
    private static final String ATTEMPT_NO_PREFIX = "ATMP";
    private static final String EVENT_ID_PREFIX = "EVT";

    private final PaymentOrderRepository paymentOrderRepository;
    private final PaymentAttemptRepository paymentAttemptRepository;
    private final OrderCenterPort orderCenterPort;
    private final MerchantRouteResolver merchantRouteResolver;
    private final IdempotencyStore idempotencyStore;
    private final OutboxEventAppender outboxAppender;
    private final IdGenerator idGenerator;
    private final Clock clock;
    private final Map<String, PaymentChannelPort> channels;

    public PaymentApplicationService(
            PaymentOrderRepository paymentOrderRepository,
            PaymentAttemptRepository paymentAttemptRepository,
            OrderCenterPort orderCenterPort,
            MerchantRouteResolver merchantRouteResolver,
            IdempotencyStore idempotencyStore,
            OutboxEventAppender outboxAppender,
            IdGenerator idGenerator,
            Clock clock,
            List<PaymentChannelPort> channelAdapters) {
        this.paymentOrderRepository = paymentOrderRepository;
        this.paymentAttemptRepository = paymentAttemptRepository;
        this.orderCenterPort = orderCenterPort;
        this.merchantRouteResolver = merchantRouteResolver;
        this.idempotencyStore = idempotencyStore;
        this.outboxAppender = outboxAppender;
        this.idGenerator = idGenerator;
        this.clock = clock;
        this.channels = channelAdapters.stream()
                .collect(Collectors.toUnmodifiableMap(PaymentChannelPort::channelCode, Function.identity()));
    }

    /**
     * 创建支付单：金额与币种全部来自订单中心，渠道与商户由服务端决定。
     */
    @Transactional
    public PaymentView createPayment(AppContext context, CreatePaymentCommand command, String idempotencyKey) {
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
            return PaymentView.from(requirePayment(context, record.resourceNo()));
        }

        requireChannel(command.channelCode());

        List<PaymentOrder> active = paymentOrderRepository.findActiveByOrderNo(
                context.appId(), context.tenantId(), command.orderNo());
        if (!active.isEmpty()) {
            PaymentOrder activePayment = active.get(0);
            requireSameChannel(activePayment, command.channelCode());
            log.info("订单已存在同渠道有效支付单，直接返回 orderNo={} paymentNo={}",
                    command.orderNo(), activePayment.paymentNo());
            return PaymentView.from(activePayment);
        }

        OrderSnapshot order = orderCenterPort.fetchOrder(context.appId(), context.tenantId(), command.orderNo());
        validateOrderPayable(order, context);
        Money amount = Money.of(order.payableAmount(), order.currency());

        MerchantRoute route = merchantRouteResolver.resolve(context.appId(), context.tenantId(), command.channelCode());
        CreatePaymentSpec spec = new CreatePaymentSpec(
                idGenerator.next(PAYMENT_NO_PREFIX),
                order.orderNo(),
                context.appId(),
                context.tenantId(),
                route.merchantId(),
                route.channelCode(),
                command.paymentMethod(),
                amount,
                new ClientContext(command.terminal(), command.openid(), command.ipAddress()));

        PaymentOrder payment = PaymentOrder.create(spec, now, idGenerator.next(EVENT_ID_PREFIX));
        try {
            paymentOrderRepository.insert(payment);
            idempotencyStore.save(new IdempotencyRecord(SCOPE_CREATE, context.appId(), context.tenantId(),
                    idempotencyKey, requestHash, payment.paymentNo(), now));
        } catch (DuplicateResourceException e) {
            log.warn("并发创建支付单冲突，返回已存在支付单 orderNo={}", command.orderNo());
            return paymentOrderRepository.findActiveByOrderNo(context.appId(), context.tenantId(), command.orderNo())
                    .stream().findFirst().map(concurrentPayment -> {
                        requireSameChannel(concurrentPayment, command.channelCode());
                        return PaymentView.from(concurrentPayment);
                    })
                    .orElseThrow(() -> new SystemException(TradeErrorCode.SYSTEM_ERROR, "并发创建支付单失败", e));
        }

        outboxAppender.appendAll(payment.pullEvents());
        log.info("支付单创建成功 paymentNo={} orderNo={} amount={} channel={} merchant={}",
                payment.paymentNo(), payment.orderNo(), payment.amount().amount(),
                payment.channelCode(), payment.merchantId());
        return PaymentView.from(payment);
    }

    @Transactional(readOnly = true)
    public PaymentView getPayment(AppContext context, String paymentNo) {
        return PaymentView.from(requirePayment(context, paymentNo));
    }

    /**
     * 后台支付单分页查询。appId/tenantId 强制取上下文；page 从 0 开始，size 收敛到 [1,100]。
     */
    @Transactional(readOnly = true)
    public PageView<PaymentView> searchPayments(AppContext context, int page, int size,
                                                String paymentNo, String orderNo, String channelCode,
                                                String status, Instant from, Instant to) {
        int normalizedPage = Math.max(page, 0);
        int normalizedSize = Math.min(Math.max(size, 1), 100);
        PaymentSearchFilter filter = new PaymentSearchFilter(
                context.appId(), context.tenantId(),
                blankToNull(paymentNo), blankToNull(orderNo), blankToNull(channelCode),
                parsePaymentStatus(status), from, to);
        long total = paymentOrderRepository.countSearch(filter);
        List<PaymentView> items = paymentOrderRepository
                .search(filter, normalizedSize, (long) normalizedPage * normalizedSize)
                .stream()
                .map(PaymentView::from)
                .toList();
        return new PageView<>(items, normalizedPage, normalizedSize, total);
    }

    private PaymentStatus parsePaymentStatus(String status) {
        if (status == null || status.isBlank()) {
            return null;
        }
        try {
            return PaymentStatus.valueOf(status.trim().toUpperCase());
        } catch (IllegalArgumentException e) {
            throw new BusinessException(TradeErrorCode.VALIDATION_ERROR, "非法支付状态: " + status);
        }
    }

    private String blankToNull(String value) {
        return value == null || value.isBlank() ? null : value.trim();
    }

    @Transactional(readOnly = true)
    public PaymentStatusView getStatus(AppContext context, String paymentNo) {
        return PaymentStatusView.from(requirePayment(context, paymentNo));
    }

    /**
     * 发起支付：创建支付尝试 → 调用渠道 → 回写支付单状态并发布事件。
     */
    @Transactional
    public PayResultView pay(AppContext context, String paymentNo, PayCommand command) {
        PaymentOrder payment = requirePayment(context, paymentNo);
        if (payment.status() == PaymentStatus.SUCCEEDED) {
            log.info("支付单已成功，忽略重复发起 paymentNo={}", paymentNo);
            return new PayResultView(payment.paymentNo(), null, payment.status().name(),
                    null, null, null, "支付单已支付成功");
        }

        PaymentChannelPort channel = requireChannel(payment.channelCode());
        MerchantRoute route = merchantRouteResolver.resolveByMerchant(payment.merchantId(), payment.channelCode());
        Instant now = clock.instant();

        payment.markPaying(now);
        PaymentAttempt attempt = PaymentAttempt.create(idGenerator.next(ATTEMPT_NO_PREFIX),
                payment.paymentNo(), payment.channelCode(), payment.merchantId(), now);
        attempt.markPaying();
        paymentAttemptRepository.insert(attempt);

        ChannelPayResult result = channel.pay(new ChannelPayRequest(
                payment.paymentNo(),
                attempt.attemptNo(),
                payment.orderNo(),
                payment.merchantId(),
                payment.channelCode(),
                command.paymentMethod() == null || command.paymentMethod().isBlank()
                        ? payment.paymentMethod() : command.paymentMethod(),
                payment.amount().currency(),
                payment.amount().amount(),
                new ClientContext(command.terminal(), command.openid(), command.ipAddress())), route.credentials());

        switch (result.status()) {
            case SUCCESS -> {
                attempt.markSuccess(result.channelTradeNo(), result.credentialPayload(), now);
                paymentAttemptRepository.update(attempt);
                payment.succeed(payment.amount(), now, now, idGenerator.next(EVENT_ID_PREFIX));
                persist(payment);
                log.info("渠道支付成功 paymentNo={} channelTradeNo={}", paymentNo, result.channelTradeNo());
            }
            case FAILED -> {
                attempt.markFailed(result.errorCode(), result.errorMessage(), now);
                paymentAttemptRepository.update(attempt);
                payment.fail(result.errorMessage(), now, idGenerator.next(EVENT_ID_PREFIX));
                persist(payment);
                log.warn("渠道支付失败 paymentNo={} code={} message={}",
                        paymentNo, result.errorCode(), result.errorMessage());
            }
            case PENDING -> {
                persist(payment);
                log.info("渠道已受理，等待用户完成支付或异步回调 paymentNo={}", paymentNo);
            }
            case UNKNOWN -> {
                attempt.markUnknown(result.errorMessage(), now);
                paymentAttemptRepository.update(attempt);
                payment.markUnknown(result.errorMessage() == null ? "渠道结果未定" : result.errorMessage(), now);
                persist(payment);
                log.warn("渠道支付结果未定，需查询或对账确认 paymentNo={}", paymentNo);
            }
        }

        return new PayResultView(payment.paymentNo(), attempt.attemptNo(), payment.status().name(),
                result.channelTradeNo(), result.credentialPayload(), result.errorCode(), result.errorMessage());
    }

    @Transactional
    public PaymentView closePayment(AppContext context, ClosePaymentCommand command) {
        PaymentOrder payment = requirePayment(context, command.paymentNo());
        payment.close(command.reason(), clock.instant(), idGenerator.next(EVENT_ID_PREFIX));
        persist(payment);
        return PaymentView.from(payment);
    }

    private void validateOrderPayable(OrderSnapshot order, AppContext context) {
        if (!order.appId().equals(context.appId()) || !order.tenantId().equals(context.tenantId())) {
            throw new BusinessException(TradeErrorCode.FORBIDDEN, "订单不属于当前应用或租户: " + order.orderNo());
        }
        if (!order.isPayable()) {
            throw new BusinessException(TradeErrorCode.PAYMENT_ORDER_NOT_PAYABLE,
                    "订单当前状态不可支付: " + order.status());
        }
        if (order.paidAmount() > 0) {
            throw new BusinessException(TradeErrorCode.PAYMENT_ORDER_NOT_PAYABLE, "订单已支付，不能重复创建支付单");
        }
        if (order.payableAmount() <= 0) {
            throw new BusinessException(TradeErrorCode.PAYMENT_AMOUNT_MISMATCH, "订单应付金额必须大于 0");
        }
        if (order.expireAt() != null && !order.expireAt().isAfter(clock.instant())) {
            throw new BusinessException(TradeErrorCode.PAYMENT_ORDER_NOT_PAYABLE, "订单已过期");
        }
    }

    private void persist(PaymentOrder payment) {
        if (payment.pendingHistory().isEmpty()) {
            return;
        }
        paymentOrderRepository.update(payment);
        outboxAppender.appendAll(payment.pullEvents());
    }

    PaymentOrder requirePayment(AppContext context, String paymentNo) {
        return paymentOrderRepository.findByPaymentNo(context.appId(), context.tenantId(), paymentNo)
                .orElseThrow(() -> new BusinessException(TradeErrorCode.PAYMENT_NOT_FOUND, "支付单不存在: " + paymentNo));
    }

    private void requireSameChannel(PaymentOrder existing, String requestedChannel) {
        if (!existing.channelCode().equals(requestedChannel)) {
            throw new BusinessException(TradeErrorCode.PAYMENT_STATE_CONFLICT,
                    "订单已存在渠道为 " + existing.channelCode() + " 的有效支付单: " + existing.paymentNo());
        }
    }

    PaymentChannelPort requireChannel(String channelCode) {
        PaymentChannelPort channel = channels.get(channelCode);
        if (channel == null) {
            throw new BusinessException(TradeErrorCode.PAYMENT_CHANNEL_UNSUPPORTED, "不支持的支付渠道: " + channelCode);
        }
        return channel;
    }

    private String requestHash(CreatePaymentCommand command) {
        return Hashing.sha256Hex(command.orderNo() + "|" + command.channelCode() + "|" + command.paymentMethod());
    }
}
