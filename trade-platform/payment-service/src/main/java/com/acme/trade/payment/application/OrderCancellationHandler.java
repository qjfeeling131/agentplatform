package com.acme.trade.payment.application;

import com.acme.trade.payment.domain.model.PaymentOrder;
import com.acme.trade.payment.domain.port.ChannelPayResult;
import com.acme.trade.payment.domain.port.PaymentOrderRepository;
import com.acme.trade.shared.error.BusinessException;
import com.acme.trade.shared.error.TradeErrorCode;
import com.acme.trade.shared.event.EventEnvelope;
import com.acme.trade.shared.id.IdGenerator;
import com.acme.trade.shared.outbox.OutboxEventAppender;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import java.time.Clock;
import java.time.Instant;
import java.util.List;

/**
 * 支付中心消费订单事件（V1.1）：处理取消/关闭与支付的竞争窗口，以及订单中心发起的竞争补偿请求。
 *
 * <p>订阅 {@code order.order.#}，覆盖：</p>
 * <ul>
 *   <li>{@code order.cancelled} / {@code order.closed}：按订单查活跃支付单——
 *       未支付直接关单；支付成功则在同事务内发起 {@code RFC-<paymentNo>} 确定性全额自动退款；
 *       支付中/未知则先实时查单一次，按渠道终态决策，仍未知则抛出可重试异常进入 event_retry；</li>
 *   <li>{@code order.compensation.requested}：订单侧安全网检测到竞争后直接指定支付号要求补偿，
 *       走同一个 {@link AutoCompensationService}，与取消事件收敛为同一笔 RFC 退款。</li>
 * </ul>
 *
 * <p>幂等：消费台账 inbox 唯一键 + AUTO_REFUND 幂等作用域 + RFC 单号唯一约束三重保证；
 * 本类不自行开启事务，所有写操作加入 {@code EventConsumptionTemplate} 的 T1 事务，
 * inbox 标记与业务写入原子提交。</p>
 */
@Component
public class OrderCancellationHandler {

    public static final String CONSUMER_NAME = "payment-service.order-events";

    private static final Logger log = LoggerFactory.getLogger(OrderCancellationHandler.class);
    private static final String EVENT_ID_PREFIX = "EVT";

    private final PaymentOrderRepository paymentOrderRepository;
    private final PaymentRecoveryService paymentRecoveryService;
    private final AutoCompensationService autoCompensationService;
    private final OutboxEventAppender outboxAppender;
    private final IdGenerator idGenerator;
    private final Clock clock;
    private final ObjectMapper objectMapper;

    public OrderCancellationHandler(PaymentOrderRepository paymentOrderRepository,
                                    PaymentRecoveryService paymentRecoveryService,
                                    AutoCompensationService autoCompensationService,
                                    OutboxEventAppender outboxAppender,
                                    IdGenerator idGenerator,
                                    Clock clock,
                                    ObjectMapper objectMapper) {
        this.paymentOrderRepository = paymentOrderRepository;
        this.paymentRecoveryService = paymentRecoveryService;
        this.autoCompensationService = autoCompensationService;
        this.outboxAppender = outboxAppender;
        this.idGenerator = idGenerator;
        this.clock = clock;
        this.objectMapper = objectMapper;
    }

    /**
     * 供 EventConsumptionTemplate / MQ 监听器 / 内部 HTTP 入口以方法引用方式调用。
     */
    public void handleEnvelope(EventEnvelope envelope) {
        String eventType = envelope.eventType();
        if (eventType == null || eventType.isBlank()) {
            log.warn("收到无 eventType 的事件，忽略 eventId={}", envelope.eventId());
            return;
        }
        switch (eventType) {
            case "order.cancelled", "order.closed" -> handleOrderTerminal(envelope, eventType);
            case "order.compensation.requested" -> handleCompensationRequested(envelope);
            default -> log.debug("非订单终止/补偿事件，ACK 忽略 eventType={} eventId={}",
                    eventType, envelope.eventId());
        }
    }

    private void handleOrderTerminal(EventEnvelope envelope, String eventType) {
        OrderTerminalData data = readData(envelope, OrderTerminalData.class);
        String orderNo = requireText(data.orderNo(), "orderNo", envelope);
        String appId = firstNonBlank(envelope.appId(), data.appId());
        String tenantId = firstNonBlank(envelope.tenantId(), data.tenantId());
        requireContext(appId, tenantId, envelope);

        List<PaymentOrder> activePayments =
                paymentOrderRepository.findActiveByOrderNo(appId, tenantId, orderNo);
        if (activePayments.isEmpty()) {
            log.info("订单终止事件到达但无未关闭支付单，直接 ACK eventId={} orderNo={} type={}",
                    envelope.eventId(), orderNo, eventType);
            return;
        }

        String reason = "订单" + ("order.closed".equals(eventType) ? "关闭" : "取消")
                + (data.reason() == null || data.reason().isBlank() ? "" : ": " + data.reason());
        Instant now = clock.instant();

        for (PaymentOrder payment : activePayments) {
            switch (payment.status()) {
                case SUCCEEDED -> {
                    log.warn("检测到取消/关闭与支付成功竞争，发起自动全额退款 "
                                    + "eventId={} orderNo={} paymentNo={}",
                            envelope.eventId(), orderNo, payment.paymentNo());
                    autoCompensationService.compensate(payment, envelope.traceId(), reason);
                }
                case CREATED, FAILED -> closeUnpaidPayment(payment, reason, now);
                case PAYING, UNKNOWN -> reconcileInFlightPayment(payment, reason, now, envelope);
                case CLOSED -> log.info("支付单已关闭，幂等跳过 paymentNo={}", payment.paymentNo());
            }
        }
    }

    private void handleCompensationRequested(EventEnvelope envelope) {
        CompensationRequestedData data = readData(envelope, CompensationRequestedData.class);
        String paymentNo = requireText(data.paymentNo(), "paymentNo", envelope);
        String appId = firstNonBlank(envelope.appId(), data.appId());
        String tenantId = firstNonBlank(envelope.tenantId(), data.tenantId());
        requireContext(appId, tenantId, envelope);

        String reason = firstNonBlank(data.reason(),
                "订单中心安全网检测到取消/支付竞争，请求自动补偿");
        AutoCompensationService.CompensationOutcome outcome = autoCompensationService.compensate(
                appId, tenantId, envelope.traceId(), paymentNo, reason);
        log.info("订单补偿请求处理完成 eventId={} paymentNo={} action={} refundNo={} skipReason={}",
                envelope.eventId(), paymentNo, outcome.action(), outcome.refundNo(), outcome.skipReason());
        if ("SKIPPED".equals(outcome.action()) && isRetryableCompensationSkip(outcome.skipReason())) {
            // 补偿指令是必须达成资金收敛的确定性指令：支付单尚处 CREATED/PAYING/UNKNOWN 非终态时，
            // 不能直接 ACK 丢弃（后续渠道可能实际扣款）。抛出后由 EventConsumptionTemplate 写
            // event_retry 退避重投，超过上限进入应用 DLQ，待支付状态明确后由 Ops 重放收敛。
            // FAILED/CLOSED（确认未扣款）与 FULLY_REFUNDED（已完成退款）是安全终态，正常 ACK。
            throw new OrderEventRetryableException(
                    "补偿请求到达但支付单暂处于非终态，等待状态明确后重试 paymentNo=" + paymentNo
                            + " skipReason=" + outcome.skipReason());
        }
    }

    /**
     * 仅「钱是否已收」尚不确定的状态需要重试；确认未收款或已全额退款的终态无需重试。
     */
    private static boolean isRetryableCompensationSkip(String skipReason) {
        if (skipReason == null) {
            return false;
        }
        return switch (skipReason) {
            case "STATUS_CREATED", "STATUS_PAYING", "STATUS_UNKNOWN" -> true;
            default -> false;
        };
    }

    private void closeUnpaidPayment(PaymentOrder payment, String reason, Instant now) {
        payment.close(reason, now, idGenerator.next(EVENT_ID_PREFIX));
        paymentOrderRepository.update(payment);
        outboxAppender.appendAll(payment.pullEvents());
        log.info("订单终止，未支付支付单已关闭 paymentNo={} fromStatus={}",
                payment.paymentNo(), payment.status());
    }

    private void reconcileInFlightPayment(PaymentOrder payment, String reason, Instant now,
                                          EventEnvelope envelope) {
        ChannelPayResult result = paymentRecoveryService.queryChannelOnce(payment);
        switch (result.status()) {
            case SUCCESS -> {
                // 渠道确认已扣款：先落成功态与 payment.succeeded 事件，再在同一事务自动全额退款。
                payment.succeed(payment.amount(), now, now, idGenerator.next(EVENT_ID_PREFIX));
                paymentOrderRepository.update(payment);
                outboxAppender.appendAll(payment.pullEvents());
                log.warn("竞争窗口实时查单确认支付成功，转入自动退款 eventId={} paymentNo={}",
                        envelope.eventId(), payment.paymentNo());
                autoCompensationService.compensate(payment, envelope.traceId(),
                        reason + "；实时查单确认支付成功，系统自动退款");
            }
            case FAILED -> {
                payment.fail("订单终止且实时查单确认支付失败: "
                                + (result.errorMessage() == null ? "渠道失败" : result.errorMessage()),
                        now, idGenerator.next(EVENT_ID_PREFIX));
                payment.close(reason, now, idGenerator.next(EVENT_ID_PREFIX));
                paymentOrderRepository.update(payment);
                outboxAppender.appendAll(payment.pullEvents());
                log.info("订单终止，查单确认失败后关闭支付单 paymentNo={}", payment.paymentNo());
            }
            case PENDING, UNKNOWN -> {
                // 绝不把未知状态误判为失败/关闭：抛出后由 EventConsumptionTemplate 写 event_retry，
                // 退避后经 MQ/HTTP 重投再次核对；超过最大次数进入应用 DLQ 供人工重放。
                throw new OrderEventRetryableException(
                        "订单终止时支付结果仍未确定 paymentNo=" + payment.paymentNo()
                                + " channelStatus=" + result.status());
            }
        }
    }

    private <T> T readData(EventEnvelope envelope, Class<T> type) {
        String json = envelope.dataJson() == null || envelope.dataJson().isBlank()
                ? "{}" : envelope.dataJson();
        try {
            return objectMapper.readValue(json, type);
        } catch (Exception e) {
            throw new BusinessException(TradeErrorCode.VALIDATION_ERROR,
                    "订单事件 data 反序列化失败 eventId=" + envelope.eventId()
                            + " type=" + envelope.eventType() + " cause=" + e.getMessage());
        }
    }

    private static String requireText(String value, String field, EventEnvelope envelope) {
        if (value == null || value.isBlank()) {
            throw new BusinessException(TradeErrorCode.VALIDATION_ERROR,
                    "订单事件缺少必填字段 " + field + " eventId=" + envelope.eventId());
        }
        return value;
    }

    private static void requireContext(String appId, String tenantId, EventEnvelope envelope) {
        if (appId == null || appId.isBlank() || tenantId == null || tenantId.isBlank()) {
            throw new BusinessException(TradeErrorCode.APP_CONTEXT_MISSING,
                    "订单事件缺少 appId/tenantId eventId=" + envelope.eventId());
        }
    }

    private static String firstNonBlank(String preferred, String fallback) {
        if (preferred != null && !preferred.isBlank()) {
            return preferred;
        }
        return fallback;
    }

    /**
     * 可重试的消费异常：渠道结果仍未知等暂时性情形。
     * EventConsumptionTemplate 捕获后写 event_retry 并按退避重投，不进入毒消息 DLQ。
     */
    public static class OrderEventRetryableException extends RuntimeException {
        public OrderEventRetryableException(String message) {
            super(message);
        }
    }

    /** order.cancelled / order.closed 的 data 载荷（忽略其余字段）。 */
    @JsonIgnoreProperties(ignoreUnknown = true)
    public record OrderTerminalData(String eventId,
                                    String orderNo,
                                    String appId,
                                    String tenantId,
                                    String reason,
                                    String operator) {
    }

    /** order.compensation.requested 的 data 载荷。 */
    @JsonIgnoreProperties(ignoreUnknown = true)
    public record CompensationRequestedData(String eventId,
                                            String orderNo,
                                            String appId,
                                            String tenantId,
                                            String paymentNo,
                                            Long amount,
                                            String currency,
                                            String reason) {
    }
}
