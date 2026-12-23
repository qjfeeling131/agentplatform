package com.acme.trade.payment.application;

import com.acme.trade.payment.domain.model.PaymentOrder;
import com.acme.trade.payment.domain.port.ChannelPayRequest;
import com.acme.trade.payment.domain.port.ChannelPayResult;
import com.acme.trade.payment.domain.port.MerchantRoute;
import com.acme.trade.payment.domain.port.MerchantRouteResolver;
import com.acme.trade.payment.domain.port.PaymentChannelPort;
import com.acme.trade.payment.domain.port.PaymentOrderRepository;
import com.acme.trade.shared.error.BusinessException;
import com.acme.trade.shared.error.TradeErrorCode;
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

    /**
     * 连续查单未决的升级阈值：达到后打 ERROR 运维告警并保留原状态，绝不做假失败。
     * 字段注入以保留既有 9 参构造器与单元测试；非 Spring 环境默认 0 表示不启用升级判断。
     */
    @Value("${trade.payment.recovery-max-attempts:20}")
    private int recoveryMaxAttempts;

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
        this.channels = channelAdapters.stream()
                .collect(Collectors.toUnmodifiableMap(PaymentChannelPort::channelCode, Function.identity()));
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
        ChannelPayResult result = queryChannelOnce(payment, channel);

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
            case PENDING, UNKNOWN -> {
                int attempts = paymentOrderRepository.incrementRecoveryAttempts(payment.paymentNo(), now);
                if (recoveryMaxAttempts > 0 && attempts >= recoveryMaxAttempts) {
                    // 升级但不改判状态：资金状态仍以渠道/对账为准，避免误判引发错误退款或关单。
                    log.error("RECOVERY_ESCALATED 支付单连续查单未决达到阈值，转人工/对账处理 "
                                    + "paymentNo={} status={} attempts={} threshold={}",
                            payment.paymentNo(), payment.status(), attempts, recoveryMaxAttempts);
                } else {
                    log.debug("支付结果仍未定，保留 {} 待下轮核对 paymentNo={} attempts={}",
                            payment.status(), payment.paymentNo(), attempts);
                }
            }
        }
    }

    /**
     * 供订单取消/关闭竞争处理器在同一业务事务内对 PAYING/UNKNOWN 支付单做一次实时查单。
     * 与定时恢复共用相同的渠道查询构造，避免两条链路语义漂移。
     */
    public ChannelPayResult queryChannelOnce(PaymentOrder payment) {
        PaymentChannelPort channel = channels.get(payment.channelCode());
        if (channel == null) {
            throw new BusinessException(TradeErrorCode.PAYMENT_CHANNEL_UNSUPPORTED,
                    "支付单渠道未接入，无法实时查单 paymentNo=" + payment.paymentNo()
                            + " channel=" + payment.channelCode());
        }
        return queryChannelOnce(payment, channel);
    }

    private ChannelPayResult queryChannelOnce(PaymentOrder payment, PaymentChannelPort channel) {
        MerchantRoute route = merchantRouteResolver.resolveByMerchant(payment.merchantId(), payment.channelCode());
        ChannelPayRequest query = new ChannelPayRequest(
                payment.paymentNo(), null, payment.orderNo(), payment.merchantId(), payment.channelCode(),
                payment.paymentMethod(), payment.amount().currency(), payment.amount().amount(),
                payment.clientContext());
        return channel.queryPayment(query, route.credentials());
    }
}
