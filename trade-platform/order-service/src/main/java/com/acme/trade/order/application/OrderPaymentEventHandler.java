package com.acme.trade.order.application;

import com.acme.trade.order.application.event.PaymentEventPayloads;
import com.acme.trade.order.domain.model.OrderRefundRecord;
import com.acme.trade.order.domain.model.TradeOrder;
import com.acme.trade.order.domain.port.OrderRefundViewRepository;
import com.acme.trade.order.domain.port.OrderRepository;
import com.acme.trade.shared.error.BusinessException;
import com.acme.trade.shared.error.TradeErrorCode;
import com.acme.trade.shared.event.EventConsumptionStore;
import com.acme.trade.shared.id.IdGenerator;
import com.acme.trade.shared.money.Money;
import com.acme.trade.shared.outbox.DomainEventSerializer;
import com.acme.trade.shared.outbox.OutboxEventAppender;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Instant;

/**
 * 消费支付中心事件并驱动订单状态机。
 *
 * <p>消费侧幂等：同一 eventId 只处理一次；事件表登记与业务更新在同一事务内完成。</p>
 */
@Service
public class OrderPaymentEventHandler {

    private static final Logger log = LoggerFactory.getLogger(OrderPaymentEventHandler.class);

    private static final String CONSUMER_NAME = "order-service.payment-events";
    private static final String EVENT_ID_PREFIX = "EVT";

    private final OrderRepository orderRepository;
    private final OrderRefundViewRepository refundViewRepository;
    private final EventConsumptionStore eventConsumptionStore;
    private final OutboxEventAppender outboxAppender;
    private final DomainEventSerializer serializer;
    private final IdGenerator idGenerator;
    private final Clock clock;

    public OrderPaymentEventHandler(
            OrderRepository orderRepository,
            OrderRefundViewRepository refundViewRepository,
            EventConsumptionStore eventConsumptionStore,
            OutboxEventAppender outboxAppender,
            DomainEventSerializer serializer,
            IdGenerator idGenerator,
            Clock clock) {
        this.orderRepository = orderRepository;
        this.refundViewRepository = refundViewRepository;
        this.eventConsumptionStore = eventConsumptionStore;
        this.outboxAppender = outboxAppender;
        this.serializer = serializer;
        this.idGenerator = idGenerator;
        this.clock = clock;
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
        order.markPaying(now);
        persist(order);
    }

    private void onPaymentSucceeded(PaymentEventPayloads.PaymentSucceeded payload, Instant now) {
        TradeOrder order = requireOrder(payload.appId(), payload.tenantId(), payload.orderNo());
        Instant paidAt = payload.paidAt() == null ? now : payload.paidAt();
        order.applyPaymentSuccess(Money.of(payload.amount(), payload.currency()), paidAt, now,
                idGenerator.next(EVENT_ID_PREFIX));
        persist(order);
    }

    private void onRefundProcessing(PaymentEventPayloads.RefundProcessing payload, Instant now) {
        TradeOrder order = requireOrder(payload.appId(), payload.tenantId(), payload.orderNo());
        order.beginRefund(now);
        persist(order);
    }

    private void onRefundSucceeded(PaymentEventPayloads.RefundSucceeded payload, Instant now) {
        TradeOrder order = requireOrder(payload.appId(), payload.tenantId(), payload.orderNo());
        Instant succeededAt = payload.succeededAt() == null ? now : payload.succeededAt();
        order.applyRefund(Money.of(payload.refundAmount(), payload.currency()), now, idGenerator.next(EVENT_ID_PREFIX));
        persist(order);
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
}
