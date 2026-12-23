package com.acme.trade.order.interfaces.rest;

import com.acme.trade.event.dlq.DeadLetterReplayService;
import com.acme.trade.event.store.DeadLetterRow;
import com.acme.trade.event.store.EventBusJdbcStore;
import com.acme.trade.event.store.RetryRow;
import com.acme.trade.order.domain.port.OrderCompensationRepository;
import com.acme.trade.order.interfaces.rest.support.RequestContextResolver;
import com.acme.trade.shared.context.AppContext;
import com.acme.trade.shared.error.BusinessException;
import com.acme.trade.shared.error.TradeErrorCode;
import com.acme.trade.shared.outbox.OutboxMessage;
import com.acme.trade.shared.outbox.OutboxStore;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.Map;

/**
 * 订单中心运维接口（V1.1 EventOps）。
 *
 * <p>覆盖：Outbox 死信人工重投、消费侧应用死信查询/重放、按 eventId 的事件链路聚合、
 * 取消/支付竞争补偿状态查询。所有端点强制校验网关注入的应用上下文头。</p>
 *
 * <p>分层约束：本控制器只依赖 shared 端口、trade-event-spring 通用存储/重放服务与
 * order domain 端口，不依赖 infrastructure 包，满足 ArchUnit interfaces 规则。</p>
 */
@RestController
@RequestMapping("/api/v1/orders/operations")
public class OrderOperationsController {

    private final RequestContextResolver contextResolver;
    private final OutboxStore outboxStore;
    private final EventBusJdbcStore eventBusStore;
    private final DeadLetterReplayService deadLetterReplayService;
    private final OrderCompensationRepository compensationRepository;
    private final Clock clock;

    public OrderOperationsController(RequestContextResolver contextResolver,
                                     OutboxStore outboxStore,
                                     EventBusJdbcStore eventBusStore,
                                     DeadLetterReplayService deadLetterReplayService,
                                     OrderCompensationRepository compensationRepository,
                                     Clock clock) {
        this.contextResolver = contextResolver;
        this.outboxStore = outboxStore;
        this.eventBusStore = eventBusStore;
        this.deadLetterReplayService = deadLetterReplayService;
        this.compensationRepository = compensationRepository;
        this.clock = clock;
    }

    // ==================== Outbox 死信（生产侧） ====================

    @GetMapping("/outbox/dead-letters")
    public List<OutboxEventView> listOutboxDeadLetters(@RequestParam(defaultValue = "50") int limit,
                                                        HttpServletRequest request) {
        contextResolver.resolve(request);
        return outboxStore.fetchDeadLetters(clamp(limit)).stream()
                .map(OutboxEventView::from)
                .toList();
    }

    @PostMapping("/outbox/dead-letters/{eventId}/requeue")
    public Map<String, Object> requeueOutboxDeadLetter(@PathVariable String eventId,
                                                       HttpServletRequest request) {
        contextResolver.resolve(request);
        boolean requeued = outboxStore.requeueDeadLetter(eventId, clock.instant());
        if (!requeued) {
            throw new BusinessException(TradeErrorCode.NOT_FOUND, "Outbox 死信事件不存在或已被重投: " + eventId);
        }
        return Map.of("eventId", eventId, "requeued", true);
    }

    // ==================== 消费侧应用死信（Inbox/Retry/DLQ） ====================

    @GetMapping("/event-dead-letters")
    public List<EventDeadLetterView> listEventDeadLetters(@RequestParam(required = false) String status,
                                                           @RequestParam(defaultValue = "50") int limit,
                                                           HttpServletRequest request) {
        contextResolver.resolve(request);
        return deadLetterReplayService.list(status, clamp(limit)).stream()
                .map(EventDeadLetterView::from)
                .toList();
    }

    @PostMapping("/event-dead-letters/{id}/replay")
    public EventDeadLetterView replayEventDeadLetter(@PathVariable long id,
                                                     HttpServletRequest request) {
        AppContext context = contextResolver.resolve(request);
        DeadLetterRow replayed = deadLetterReplayService.replay(id, context.appId())
                .orElseThrow(() -> new BusinessException(TradeErrorCode.NOT_FOUND,
                        "应用死信记录不存在: id=" + id));
        return EventDeadLetterView.from(replayed);
    }

    // ==================== 事件链路聚合（按 eventId） ====================

    @GetMapping("/events/{eventId}")
    public EventChainView eventChain(@PathVariable String eventId,
                                     HttpServletRequest request) {
        contextResolver.resolve(request);
        OutboxEventView outbox = outboxStore.findByEventId(eventId)
                .map(OutboxEventView::from)
                .orElse(null);
        RetryView retry = eventBusStore.findRetryByEventId(eventId)
                .map(RetryView::from)
                .orElse(null);
        List<EventDeadLetterView> deadLetters = eventBusStore.findDeadLettersByEventId(eventId).stream()
                .map(EventDeadLetterView::from)
                .toList();
        return new EventChainView(eventId, outbox != null, outbox, retry, deadLetters);
    }

    // ==================== 取消/支付竞争补偿状态 ====================

    @GetMapping("/compensations/{orderNo}")
    public CompensationView compensation(@PathVariable String orderNo,
                                        HttpServletRequest request) {
        contextResolver.resolve(request);
        return compensationRepository.findByOrderNo(orderNo)
                .map(state -> new CompensationView(state.orderNo(), state.status(), state.refundNo()))
                .orElseThrow(() -> new BusinessException(TradeErrorCode.NOT_FOUND,
                        "订单不存在: " + orderNo));
    }

    private static int clamp(int limit) {
        return Math.max(1, Math.min(limit, 500));
    }

    /** Outbox 事件视图：不暴露 payload，避免敏感信息外泄。 */
    public record OutboxEventView(String eventId, String aggregateType, String aggregateId,
                                  String eventType, Instant occurredAt, String appId, String tenantId,
                                  long aggregateVersion, String exchangeName, String routingKey) {
        static OutboxEventView from(OutboxMessage m) {
            return new OutboxEventView(m.eventId(), m.aggregateType(), m.aggregateId(), m.eventType(),
                    m.occurredAt(), m.appId(), m.tenantId(), m.aggregateVersion(),
                    m.exchangeName(), m.routingKey());
        }
    }

    /** event_retry 行视图（不含 envelope_payload）。 */
    public record RetryView(long id, String consumerName, String eventId, String eventType,
                            String exchangeName, String routingKey, int attempts, int maxAttempts,
                            String status, String lastError, Instant nextRetryAt,
                            Instant createdAt, Instant updatedAt) {
        static RetryView from(RetryRow r) {
            return new RetryView(r.id(), r.consumerName(), r.eventId(), r.eventType(),
                    r.exchangeName(), r.routingKey(), r.attempts(), r.maxAttempts(), r.status(),
                    r.lastError(), r.nextRetryAt(), r.createdAt(), r.updatedAt());
        }
    }

    /** event_dead_letter 行视图（不含 envelope_payload）。 */
    public record EventDeadLetterView(long id, String eventId, String consumerName, String eventType,
                                      String exchangeName, String routingKey, String failureReason,
                                      int retryCount, String status, int replayCount, String replayedBy,
                                      Instant createdAt, Instant replayedAt) {
        static EventDeadLetterView from(DeadLetterRow r) {
            return new EventDeadLetterView(r.id(), r.eventId(), r.consumerName(), r.eventType(),
                    r.exchangeName(), r.routingKey(), r.failureReason(), r.retryCount(), r.status(),
                    r.replayCount(), r.replayedBy(), r.createdAt(), r.replayedAt());
        }
    }

    /** 单 eventId 的全链路视图：生产 Outbox + 消费重试 + 应用死信。 */
    public record EventChainView(String eventId, boolean inOutbox, OutboxEventView outbox,
                                 RetryView retry, List<EventDeadLetterView> deadLetters) {
    }

    /** 订单竞争补偿状态视图。 */
    public record CompensationView(String orderNo, String status, String refundNo) {
    }
}
