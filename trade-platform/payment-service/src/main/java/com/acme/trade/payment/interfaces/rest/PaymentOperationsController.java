package com.acme.trade.payment.interfaces.rest;

import com.acme.trade.payment.interfaces.rest.support.RequestContextResolver;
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
 * 支付运维接口：Outbox 死信事件的查询与人工重投（PAY-12 异常人工处理）。
 *
 * <p>接口复用网关应用上下文签名校验，只有携带合法应用身份的内部调用可访问。</p>
 */
@RestController
@RequestMapping("/api/v1/payments/operations")
public class PaymentOperationsController {

    private final OutboxStore outboxStore;
    private final RequestContextResolver contextResolver;
    private final Clock clock;

    public PaymentOperationsController(OutboxStore outboxStore,
                                       RequestContextResolver contextResolver,
                                       Clock clock) {
        this.outboxStore = outboxStore;
        this.contextResolver = contextResolver;
        this.clock = clock;
    }

    @GetMapping("/outbox/dead-letters")
    public List<DeadLetterView> listDeadLetters(@RequestParam(defaultValue = "50") int limit,
                                                HttpServletRequest request) {
        contextResolver.resolve(request);
        return outboxStore.fetchDeadLetters(limit).stream().map(DeadLetterView::from).toList();
    }

    @PostMapping("/outbox/dead-letters/{eventId}/requeue")
    public Map<String, Object> requeue(@PathVariable String eventId, HttpServletRequest request) {
        contextResolver.resolve(request);
        boolean requeued = outboxStore.requeueDeadLetter(eventId, clock.instant());
        if (!requeued) {
            throw new BusinessException(TradeErrorCode.NOT_FOUND, "死信事件不存在或已被重投: " + eventId);
        }
        return Map.of("eventId", eventId, "requeued", true);
    }

    /**
     * 死信事件视图（不暴露 payload，避免敏感信息外泄）。
     */
    public record DeadLetterView(String eventId, String aggregateType, String aggregateId,
                                 String eventType, Instant occurredAt) {
        static DeadLetterView from(OutboxMessage message) {
            return new DeadLetterView(message.eventId(), message.aggregateType(), message.aggregateId(),
                    message.eventType(), message.occurredAt());
        }
    }
}
