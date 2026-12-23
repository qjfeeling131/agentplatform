package com.acme.trade.order.application;

import com.acme.trade.order.application.event.PaymentEventPayloads;
import com.acme.trade.order.domain.event.OrderCompensationRequestedEvent;
import com.acme.trade.order.domain.model.OrderRefundRecord;
import com.acme.trade.order.domain.model.TradeOrder;
import com.acme.trade.order.domain.port.OrderCompensationRepository;
import com.acme.trade.order.domain.port.OrderRefundViewRepository;
import com.acme.trade.order.domain.port.OrderRepository;
import com.acme.trade.shared.error.BusinessException;
import com.acme.trade.shared.error.TradeErrorCode;
import com.acme.trade.shared.event.EventConsumptionStore;
import com.acme.trade.shared.event.EventEnvelope;
import com.acme.trade.shared.id.IdGenerator;
import com.acme.trade.shared.money.Money;
import com.acme.trade.shared.outbox.DomainEventSerializer;
import com.acme.trade.shared.outbox.OutboxEventAppender;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Instant;

/**
 * 消费支付中心事件并驱动订单状态机。
 *
 * <p>消费侧幂等：同一 eventId 只处理一次；事件表登记与业务更新在同一事务内完成。</p>
 *
 * <p>V1.1 竞争一致性（最高优先级）：已取消/关闭订单收到 payment.succeeded 时，不再让异常
 * 无限回滚重投，而是在同一事务追加 {@code order.compensation.requested} 安全网事件，
 * 由支付中心自动退款；refund.succeeded 回来后只写补偿状态与退款视图，订单主状态保持
 * CANCELLED/CLOSED，不放宽状态机。</p>
 */
@Service
public class OrderPaymentEventHandler {

    private static final Logger log = LoggerFactory.getLogger(OrderPaymentEventHandler.class);

    public static final String CONSUMER_NAME = "order-service.payment-events";
    private static final String EVENT_ID_PREFIX = "EVT";

    private final OrderRepository orderRepository;
    private final OrderRefundViewRepository refundViewRepository;
    private final EventConsumptionStore eventConsumptionStore;
    private final OutboxEventAppender outboxAppender;
    private final DomainEventSerializer serializer;
    private final IdGenerator idGenerator;
    private final Clock clock;
    private final OrderCompensationRepository compensationRepository;

    /** 测试/兼容构造器：无补偿列适配器时使用 no-op，安全网事件仍经 Outbox 落库。 */
    public OrderPaymentEventHandler(
            OrderRepository orderRepository,
            OrderRefundViewRepository refundViewRepository,
            EventConsumptionStore eventConsumptionStore,
            OutboxEventAppender outboxAppender,
            DomainEventSerializer serializer,
            IdGenerator idGenerator,
            Clock clock) {
        this(orderRepository, refundViewRepository, eventConsumptionStore, outboxAppender,
                serializer, idGenerator, clock, new NoopCompensationRepository());
    }

    @Autowired
    public OrderPaymentEventHandler(
            OrderRepository orderRepository,
            OrderRefundViewRepository refundViewRepository,
            EventConsumptionStore eventConsumptionStore,
            OutboxEventAppender outboxAppender,
            DomainEventSerializer serializer,
            IdGenerator idGenerator,
            Clock clock,
            OrderCompensationRepository compensationRepository) {
        this.orderRepository = orderRepository;
        this.refundViewRepository = refundViewRepository;
        this.eventConsumptionStore = eventConsumptionStore;
        this.outboxAppender = outboxAppender;
        this.serializer = serializer;
        this.idGenerator = idGenerator;
        this.clock = clock;
        this.compensationRepository = compensationRepository;
    }

    /**
     * V1.1 MQ 消费入口：Envelope.data 即原领域事件扁平 JSON。
     */
    public void handleEnvelope(EventEnvelope envelope) {
        handle(envelope.eventId(), envelope.eventType(), envelope.dataJson());
    }

    /**
     * @return true 表示本次为首消费；false 表示重复事件已忽略
     */
    @Transactional
    public boolean handle(String eventId, String eventType, String payload) {
        Instant now = clock.instant();
        if (!eventConsumptionStore.markConsumedIfAbsent(CONSUMER_NAME, eventId, now)) {
            log.info("支付事件重复投递已被忽略 eventId={} eventType={}", eventId, eventType);
            return false;
        }
        switch (eventType) {
            case "payment.created" -> onPaymentCreated(deserialize(payload, PaymentEventPayloads.PaymentCreated.class), now);
            case "payment.succeeded" -> onPaymentSucceeded(deserialize(payload, PaymentEventPayloads.PaymentSucceeded.class), now);
            case "refund.processing" -> onRefundProcessing(deserialize(payload, PaymentEventPayloads.RefundProcessing.class), now);
            case "refund.succeeded" -> onRefundSucceeded(deserialize(payload, PaymentEventPayloads.RefundSucceeded.class), now);
            case "payment.failed", "payment.closed", "refund.failed" ->
                    log.info("订单状态不受该事件影响 eventId={} eventType={}", eventId, eventType);
            default -> log.warn("未知支付事件类型，已登记消费但未处理 eventId={} eventType={}", eventId, eventType);
        }
        return true;
    }

    private void onPaymentCreated(PaymentEventPayloads.PaymentCreated payload, Instant now) {
        TradeOrder order = requireOrder(payload.appId(), payload.tenantId(), payload.orderNo());
        if (isCancelledOrClosed(order)) {
            // V1.1 §5.1：「订单已取消、状态不允许」属于业务拒绝，应业务收敛而不是盲目重试。
            // 竞争/乱序下 payment.created 只是支付单创建的过程事件，不能把终态订单拉回 PAYING；
            // 资金一致性由 payment.succeeded 安全网（触发自动退款）或 order.cancelled 到支付侧后的
            // 关单/补偿保证。此处正常返回 → Inbox PROCESSED → ACK，避免产生永远无法重放成功的毒 DLQ。
            log.info("终态订单收到滞后 payment.created，跳过订单状态机 orderNo={} status={} paymentNo={}",
                    order.orderNo(), order.status(), payload.paymentNo());
            return;
        }
        order.markPaying(now);
        persist(order);
    }

    private void onPaymentSucceeded(PaymentEventPayloads.PaymentSucceeded payload, Instant now) {
        TradeOrder order = requireOrder(payload.appId(), payload.tenantId(), payload.orderNo());
        Instant paidAt = payload.paidAt() == null ? now : payload.paidAt();
        try {
            order.applyPaymentSuccess(Money.of(payload.amount(), payload.currency()), paidAt, now,
                    idGenerator.next(EVENT_ID_PREFIX));
        } catch (BusinessException conflict) {
            if (isCancelledOrClosed(order)
                    && conflict.errorCode() == TradeErrorCode.ORDER_STATE_CONFLICT) {
                triggerCompensation(order, payload, now);
                return;
            }
            throw conflict;
        }
        persist(order);
    }

    /**
     * 竞争安全网：订单已 CANCELLED/CLOSED 却收到支付成功。
     * 同事务写补偿状态 + 补偿请求 Outbox 事件后正常提交（消费 ACK），由支付中心自动退款。
     */
    private void triggerCompensation(TradeOrder order,
                                     PaymentEventPayloads.PaymentSucceeded payload,
                                     Instant now) {
        String reason = "订单已 " + order.status() + " 但收到支付成功，触发自动退款补偿";
        log.warn("检测到取消/关闭与支付成功竞争，触发自动补偿 orderNo={} paymentNo={} amount={}",
                order.orderNo(), payload.paymentNo(), payload.amount());
        compensationRepository.markRequested(order.orderNo(), now);
        OrderCompensationRequestedEvent compensationEvent = new OrderCompensationRequestedEvent(
                idGenerator.next(EVENT_ID_PREFIX), now, order.orderNo(), order.appId(), order.tenantId(),
                payload.paymentNo(), payload.amount(), payload.currency(), reason);
        outboxAppender.append(compensationEvent);
    }

    private void onRefundProcessing(PaymentEventPayloads.RefundProcessing payload, Instant now) {
        TradeOrder order = requireOrder(payload.appId(), payload.tenantId(), payload.orderNo());
        if (isCancelledOrClosed(order)) {
            // 竞争补偿退款在订单终态上进行：不驱动订单状态机，仅等待 refund.succeeded 落补偿列
            log.info("终态订单的补偿退款处理中，跳过订单状态机 orderNo={} refundNo={}",
                    payload.orderNo(), payload.refundNo());
            return;
        }
        order.beginRefund(now);
        persist(order);
    }

    private void onRefundSucceeded(PaymentEventPayloads.RefundSucceeded payload, Instant now) {
        TradeOrder order = requireOrder(payload.appId(), payload.tenantId(), payload.orderNo());
        Instant succeededAt = payload.succeededAt() == null ? now : payload.succeededAt();

        if (isCancelledOrClosed(order)) {
            // 补偿退款确认：主状态保持 CANCELLED/CLOSED，仅记录补偿结果与退款视图
            compensationRepository.markRefunded(order.orderNo(), payload.refundNo(), now);
            log.warn("竞争补偿退款成功，订单保持 {} 并登记补偿退款 orderNo={} refundNo={}",
                    order.status(), order.orderNo(), payload.refundNo());
        } else {
            order.applyRefund(Money.of(payload.refundAmount(), payload.currency()), now,
                    idGenerator.next(EVENT_ID_PREFIX));
            persist(order);
        }
        refundViewRepository.upsert(new OrderRefundRecord(
                payload.refundNo(),
                payload.orderNo(),
                payload.paymentNo(),
                payload.appId(),
                payload.tenantId(),
                payload.currency(),
                payload.refundAmount(),
                payload.refundedTotalAmount(),
                "SUCCEEDED",
                succeededAt,
                now));
    }

    private static boolean isCancelledOrClosed(TradeOrder order) {
        return order.status() == com.acme.trade.order.domain.model.OrderStatus.CANCELLED
                || order.status() == com.acme.trade.order.domain.model.OrderStatus.CLOSED;
    }

    private void persist(TradeOrder order) {
        if (order.pendingHistory().isEmpty()) {
            return;
        }
        orderRepository.update(order);
        outboxAppender.appendAll(order.pullEvents());
        log.info("订单状态已随支付事件更新 orderNo={} status={}", order.orderNo(), order.status());
    }

    private TradeOrder requireOrder(String appId, String tenantId, String orderNo) {
        TradeOrder order = orderRepository.findByOrderNo(orderNo)
                .orElseThrow(() -> new BusinessException(TradeErrorCode.ORDER_NOT_FOUND,
                        "支付事件指向的订单不存在: " + orderNo));
        if (!order.appId().equals(appId) || !order.tenantId().equals(tenantId)) {
            throw new BusinessException(TradeErrorCode.FORBIDDEN,
                    "支付事件的应用/租户与订单不一致 orderNo=" + orderNo);
        }
        return order;
    }

    private <T> T deserialize(String payload, Class<T> type) {
        try {
            return serializer.deserialize(payload, type);
        } catch (RuntimeException e) {
            throw new BusinessException(TradeErrorCode.ORDER_EVENT_INVALID,
                    "支付事件负载无法解析为 " + type.getSimpleName(), java.util.Map.of("payload", payload));
        }
    }

    /** 未接入补偿列适配器时的 no-op 实现（纯单元测试构造路径）。 */
    private static final class NoopCompensationRepository implements OrderCompensationRepository {
        @Override
        public void markRequested(String orderNo, Instant now) {
        }

        @Override
        public void markRefunded(String orderNo, String refundNo, Instant now) {
        }

        @Override
        public void markFailed(String orderNo, String reason, Instant now) {
        }

        @Override
        public java.util.Optional<CompensationState> findByOrderNo(String orderNo) {
            return java.util.Optional.empty();
        }
    }
}
