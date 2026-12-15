package com.acme.trade.payment.application;

import com.acme.trade.payment.domain.model.PaymentOrder;
import com.acme.trade.payment.domain.model.RefundOrder;
import com.acme.trade.payment.domain.model.RefundStatus;
import com.acme.trade.payment.domain.port.ChannelNotification;
import com.acme.trade.payment.domain.port.MerchantRoute;
import com.acme.trade.payment.domain.port.MerchantRouteResolver;
import com.acme.trade.payment.domain.port.PaymentChannelPort;
import com.acme.trade.payment.domain.port.PaymentNotificationStore;
import com.acme.trade.payment.domain.port.PaymentOrderRepository;
import com.acme.trade.payment.domain.port.RefundOrderRepository;
import com.acme.trade.shared.error.BusinessException;
import com.acme.trade.shared.error.TradeErrorCode;
import com.acme.trade.shared.id.IdGenerator;
import com.acme.trade.shared.money.Money;
import com.acme.trade.shared.outbox.OutboxEventAppender;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * 处理支付渠道异步通知：验签 → 回调幂等 → 驱动支付/退款状态机。
 *
 * <p>顺序不可颠倒：先解析确定商户以取验签凭证，再验签，最后才允许修改业务状态。</p>
 */
@Service
public class ChannelNotificationService {

    private static final Logger log = LoggerFactory.getLogger(ChannelNotificationService.class);
    private static final String EVENT_ID_PREFIX = "EVT";

    private final PaymentOrderRepository paymentOrderRepository;
    private final RefundOrderRepository refundOrderRepository;
    private final PaymentNotificationStore notificationStore;
    private final MerchantRouteResolver merchantRouteResolver;
    private final OutboxEventAppender outboxAppender;
    private final IdGenerator idGenerator;
    private final Clock clock;
    private final Map<String, PaymentChannelPort> channels;

    public ChannelNotificationService(
            PaymentOrderRepository paymentOrderRepository,
            RefundOrderRepository refundOrderRepository,
            PaymentNotificationStore notificationStore,
            MerchantRouteResolver merchantRouteResolver,
            OutboxEventAppender outboxAppender,
            IdGenerator idGenerator,
            Clock clock,
            List<PaymentChannelPort> channelAdapters) {
        this.paymentOrderRepository = paymentOrderRepository;
        this.refundOrderRepository = refundOrderRepository;
        this.notificationStore = notificationStore;
        this.merchantRouteResolver = merchantRouteResolver;
        this.outboxAppender = outboxAppender;
        this.idGenerator = idGenerator;
        this.clock = clock;
        this.channels = channelAdapters.stream()
                .collect(Collectors.toUnmodifiableMap(PaymentChannelPort::channelCode, Function.identity()));
    }

    @Transactional
    public void handleNotification(String channelCode, Map<String, String> headers, String rawBody) {
        PaymentChannelPort channel = requireChannel(channelCode);

        ChannelNotification notification = channel.parseNotification(rawBody);
        MerchantRoute route = merchantRouteResolver.resolveByMerchant(notification.merchantId(), channelCode);
        channel.verifyNotification(rawBody, headers, route.credentials());

        Instant now = clock.instant();
        if (!notificationStore.markReceivedIfAbsent(channelCode, notification.notificationId(), rawBody, now)) {
            log.info("渠道回调重复，幂等忽略 channel={} notificationId={}",
                    channelCode, notification.notificationId());
            return;
        }

        if (notification.isRefundNotification()) {
            handleRefundNotification(notification, now);
        } else {
            handlePaymentNotification(notification, now);
        }
    }

    private void handlePaymentNotification(ChannelNotification notification, Instant now) {
        PaymentOrder payment = paymentOrderRepository.findByPaymentNo(notification.paymentNo())
                .orElseThrow(() -> new BusinessException(TradeErrorCode.PAYMENT_NOT_FOUND,
                        "回调指向的支付单不存在: " + notification.paymentNo()));
        String currency = notification.currency() == null ? payment.amount().currency() : notification.currency();

        switch (notification.resultStatus()) {
            case SUCCESS -> {
                Money paid = Money.of(notification.amount(), currency);
                payment.succeed(paid, notification.occurredAt() == null ? now : notification.occurredAt(),
                        now, idGenerator.next(EVENT_ID_PREFIX));
                persistPayment(payment);
                log.info("渠道回调支付成功 paymentNo={}", payment.paymentNo());
            }
            case FAILED -> {
                payment.fail("渠道回调失败", now, idGenerator.next(EVENT_ID_PREFIX));
                persistPayment(payment);
                log.warn("渠道回调支付失败 paymentNo={}", payment.paymentNo());
            }
            case PENDING, UNKNOWN -> {
                payment.markUnknown("渠道回调结果未定", now);
                persistPayment(payment);
            }
        }
    }

    private void handleRefundNotification(ChannelNotification notification, Instant now) {
        RefundOrder refund = refundOrderRepository.findByRefundNo(notification.refundNo())
                .orElseThrow(() -> new BusinessException(TradeErrorCode.REFUND_NOT_FOUND,
                        "回调指向的退款单不存在: " + notification.refundNo()));

        if (notification.resultStatus() == com.acme.trade.payment.domain.port.ChannelResultStatus.FAILED) {
            refund.fail("渠道回调退款失败", now, idGenerator.next(EVENT_ID_PREFIX));
            refundOrderRepository.update(refund);
            outboxAppender.appendAll(refund.pullEvents());
            log.warn("渠道回调退款失败 refundNo={}", refund.refundNo());
            return;
        }
        if (notification.resultStatus() != com.acme.trade.payment.domain.port.ChannelResultStatus.SUCCESS) {
            log.info("渠道退款回调结果未定，保持当前状态 refundNo={}", refund.refundNo());
            return;
        }
        if (refund.status() == RefundStatus.SUCCEEDED) {
            log.info("退款单已成功，忽略重复回调 refundNo={}", refund.refundNo());
            return;
        }

        PaymentOrder payment = paymentOrderRepository.findByPaymentNo(refund.paymentNo())
                .orElseThrow(() -> new BusinessException(TradeErrorCode.PAYMENT_NOT_FOUND,
                        "退款单对应的支付单不存在: " + refund.paymentNo()));
        payment.markRefunded(refund.refundAmount(), now);
        paymentOrderRepository.update(payment);
        outboxAppender.appendAll(payment.pullEvents());

        refund.succeed(notification.channelRefundNo(), payment.refundedAmount(), now,
                idGenerator.next(EVENT_ID_PREFIX));
        refundOrderRepository.update(refund);
        outboxAppender.appendAll(refund.pullEvents());
        log.info("渠道回调退款成功 refundNo={} paymentNo={}", refund.refundNo(), payment.paymentNo());
    }

    private void persistPayment(PaymentOrder payment) {
        if (payment.pendingHistory().isEmpty()) {
            return;
        }
        paymentOrderRepository.update(payment);
        outboxAppender.appendAll(payment.pullEvents());
    }

    private PaymentChannelPort requireChannel(String channelCode) {
        PaymentChannelPort channel = channels.get(channelCode);
        if (channel == null) {
            throw new BusinessException(TradeErrorCode.PAYMENT_CHANNEL_UNSUPPORTED,
                    "不支持的支付渠道: " + channelCode);
        }
        return channel;
    }
}
