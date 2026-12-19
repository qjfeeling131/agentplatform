package com.acme.trade.payment.application;

import com.acme.trade.payment.domain.model.PaymentOrder;
import com.acme.trade.payment.domain.port.ChannelPayRequest;
import com.acme.trade.payment.domain.port.ChannelPayResult;
import com.acme.trade.payment.domain.port.MerchantRoute;
import com.acme.trade.payment.domain.port.MerchantRouteResolver;
import com.acme.trade.payment.domain.port.PaymentChannelPort;
import com.acme.trade.payment.domain.port.PaymentOrderRepository;
import com.acme.trade.shared.id.IdGenerator;
import com.acme.trade.shared.outbox.OutboxEventAppender;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * 支付异常主动补偿：对长时间停留在 PAYING/UNKNOWN 的支付单主动查询渠道终态。
 *
 * <p>对应 PAY-08 / PAY-12 / T07：请求超时或渠道未回调时不判定失败，而是主动查询；
 * 查到明确成功/失败则驱动状态机并发布 Outbox 事件，结果仍未知则保留 UNKNOWN，
 * 交由对账差异与人工处理，避免资金状态被误判。</p>
 */
@Service
public class PaymentRecoveryService {

    private static final Logger log = LoggerFactory.getLogger(PaymentRecoveryService.class);
    private static final String EVENT_ID_PREFIX = "EVT";

    private final PaymentOrderRepository paymentOrderRepository;
    private final MerchantRouteResolver merchantRouteResolver;
    private final OutboxEventAppender outboxAppender;
    private final IdGenerator idGenerator;
    private final Clock clock;
    private final long staleAfterSeconds;
    private final int batchSize;
    private final TransactionTemplate transactionTemplate;
    private final Map<String, PaymentChannelPort> channels;

    public PaymentRecoveryService(
            PaymentOrderRepository paymentOrderRepository,
            MerchantRouteResolver merchantRouteResolver,
            OutboxEventAppender outboxAppender,
            IdGenerator idGenerator,
            Clock clock,
            List<PaymentChannelPort> channelAdapters,
            PlatformTransactionManager transactionManager,
            @Value("${trade.payment.stale-after-seconds:60}") long staleAfterSeconds,
            @Value("${trade.payment.recovery-batch-size:50}") int batchSize) {
        this.paymentOrderRepository = paymentOrderRepository;
        this.merchantRouteResolver = merchantRouteResolver;
        this.outboxAppender = outboxAppender;
        this.idGenerator = idGenerator;
        this.clock = clock;
        this.staleAfterSeconds = staleAfterSeconds;
        this.batchSize = batchSize;
        this.transactionTemplate = new TransactionTemplate(transactionManager);
        this.transactionTemplate.setPropagationBehavior(
                org.springframework.transaction.TransactionDefinition.PROPAGATION_REQUIRES_NEW);
        this.channels = channelAdapters.stream()
                .collect(Collectors.toUnmodifiableMap(PaymentChannelPort::channelCode, Function.identity()));
    }

    /**
     * 对账命中渠道成功流水时立即补偿；只有 PAYING/UNKNOWN 才允许驱动状态恢复。
     */
    public boolean compensateNow(String appId, String tenantId, String paymentNo) {
        Boolean executed = transactionTemplate.execute(tx -> {
            PaymentOrder payment = paymentOrderRepository.findByPaymentNo(appId, tenantId, paymentNo)
                    .orElse(null);
            if (payment == null || (payment.status() != com.acme.trade.payment.domain.model.PaymentStatus.PAYING
                    && payment.status() != com.acme.trade.payment.domain.model.PaymentStatus.UNKNOWN)) {
                return false;
            }
            recoverOne(payment, clock.instant());
            return true;
        });
        return Boolean.TRUE.equals(executed);
    }

    @Scheduled(fixedDelayString = "${trade.payment.recovery-interval-ms:30000}")
    public void recover() {
        Instant now = clock.instant();
        List<PaymentOrder> stuck = paymentOrderRepository.listStuckBefore(now.minusSeconds(staleAfterSeconds), batchSize);
        for (PaymentOrder payment : stuck) {
            try {
                // 每条支付单独立事务，单条失败不影响其他支付单补偿。
                transactionTemplate.executeWithoutResult(tx -> recoverOne(payment, now));
            } catch (RuntimeException e) {
                log.error("支付主动补偿失败 paymentNo={} status={}", payment.paymentNo(), payment.status(), e);
            }
        }
    }

    void recoverOne(PaymentOrder payment, Instant now) {
        PaymentChannelPort channel = channels.get(payment.channelCode());
        if (channel == null) {
            log.warn("支付单渠道未接入，无法主动补偿 paymentNo={} channel={}",
                    payment.paymentNo(), payment.channelCode());
            return;
        }
        MerchantRoute route = merchantRouteResolver.resolveByMerchant(payment.merchantId(), payment.channelCode());
        ChannelPayRequest query = new ChannelPayRequest(
                payment.paymentNo(), null, payment.orderNo(), payment.merchantId(), payment.channelCode(),
                payment.paymentMethod(), payment.amount().currency(), payment.amount().amount(),
                payment.clientContext());
        ChannelPayResult result = channel.queryPayment(query, route.credentials());

        switch (result.status()) {
            case SUCCESS -> {
                payment.succeed(payment.amount(), now, now, idGenerator.next(EVENT_ID_PREFIX));
                paymentOrderRepository.update(payment);
                outboxAppender.appendAll(payment.pullEvents());
                log.info("主动查询确认支付成功 paymentNo={}", payment.paymentNo());
            }
            case FAILED -> {
                payment.fail("主动查询确认支付失败: "
                                + (result.errorMessage() == null ? "渠道失败" : result.errorMessage()),
                        now, idGenerator.next(EVENT_ID_PREFIX));
                paymentOrderRepository.update(payment);
                outboxAppender.appendAll(payment.pullEvents());
                log.warn("主动查询确认支付失败 paymentNo={}", payment.paymentNo());
            }
            case PENDING, UNKNOWN ->
                    log.debug("支付结果仍未定，保留 UNKNOWN 待下轮核对 paymentNo={}", payment.paymentNo());
        }
    }
}
