package com.acme.trade.event.consume;

import com.acme.trade.event.backoff.BackoffPolicy;
import com.acme.trade.event.config.EventBusProperties;
import com.acme.trade.event.envelope.EnvelopeCodec;
import com.acme.trade.event.store.EventBusJdbcStore;
import com.acme.trade.event.topology.TradeTopology;
import com.acme.trade.shared.event.EventEnvelope;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Instant;

/**
 * 统一消费边界（V1.1 §4.3、§5）。
 *
 * <ol>
 *   <li>事务 T1：inbox 登记 PROCESSING（已 PROCESSED 则判定重复）→ 执行业务 Handler
 *       （加入同一事务）→ inbox 置 PROCESSED → 提交；提交成功后调用方才可 ACK。</li>
 *   <li>业务异常：T1 整体回滚（inbox 插入与业务写入一同回滚，保持 at-least-once）。</li>
 *   <li>事务 T2（独立新事务）：写 inbox FAILED、event_retry 指数退避；达到上限写
 *       event_dead_letter。随后调用方 ACK 原消息，避免 broker 无限重投。</li>
 * </ol>
 *
 * <p>毒消息（JSON 无法解析）不进入本模板，由 Listener 直接 nack(requeue=false) 并进 broker DLQ。</p>
 */
public class EventConsumptionTemplate {

    private static final Logger log = LoggerFactory.getLogger(EventConsumptionTemplate.class);

    private final PlatformTransactionManager transactionManager;
    private final EventBusJdbcStore store;
    private final BackoffPolicy backoffPolicy;
    private final EventBusProperties properties;
    private final EnvelopeCodec codec;

    public EventConsumptionTemplate(PlatformTransactionManager transactionManager,
                                    EventBusJdbcStore store,
                                    BackoffPolicy backoffPolicy,
                                    EventBusProperties properties,
                                    EnvelopeCodec codec) {
        this.transactionManager = transactionManager;
        this.store = store;
        this.backoffPolicy = backoffPolicy;
        this.properties = properties;
        this.codec = codec;
    }

    public ConsumptionOutcome consume(String consumerName, EventEnvelope envelope,
                                     DomainEventHandler handler) {
        Instant now = Instant.now();
        try {
            Boolean duplicate = new TransactionTemplate(transactionManager).execute(status -> {
                boolean alreadyProcessed = store.beginOrIsProcessed(consumerName, envelope, now);
                if (alreadyProcessed) {
                    return Boolean.TRUE;
                }
                // EVT-011：版本闸门必须在业务 Handler 之前、且与 inbox 登记处于同一事务/数据源。
                // 判定为乱序旧消息时直接抛出，T1 回滚（inbox PROCESSING 一并回滚），
                // 由 handleFailure 走既有 inbox FAILED / event_retry / event_dead_letter 通道。
                verifyAggregateVersion(consumerName, envelope);
                try {
                    handler.handle(envelope);
                } catch (RuntimeException | Error e) {
                    throw e;
                } catch (Exception e) {
                    throw new EventHandlingException(e);
                }
                store.markInboxProcessed(consumerName, envelope.eventId(), Instant.now());
                return Boolean.FALSE;
            });
            if (Boolean.TRUE.equals(duplicate)) {
                log.info("重复事件已确认并忽略 consumer={} eventId={} eventType={}",
                        consumerName, envelope.eventId(), envelope.eventType());
                return ConsumptionOutcome.DUPLICATE;
            }
            store.markRetryProcessed(consumerName, envelope.eventId(), Instant.now());
            log.info("事件消费成功 consumer={} eventId={} eventType={}",
                    consumerName, envelope.eventId(), envelope.eventType());
            return ConsumptionOutcome.PROCESSED;
        } catch (RuntimeException e) {
            return handleFailure(consumerName, envelope, e, now);
        }
    }

    /**
     * EVT-011 乱序旧版本拦截：仅当 incomingVersion &gt; 0 且同 (consumer,aggregateId) 已存在
     * 严格更高的 PROCESSED 高水位（lastVersion &gt; 0 且 incoming &lt; last）时拒绝。
     *
     * <p>兼容边界：相同版本放行（同版本可有多个不同事件）；incoming &gt;= last 放行；
     * incoming=0、aggregateId 缺失或开关关闭时完全降级为旧的 (consumer,eventId) 幂等；
     * 重复 eventId 在进入本方法前已按 DUPLICATE 返回。</p>
     */
    private void verifyAggregateVersion(String consumerName, EventEnvelope envelope) {
        if (!properties.isVersionOrderCheckEnabled()) {
            return;
        }
        long incomingVersion = envelope.aggregateVersion();
        String aggregateId = envelope.aggregateId();
        if (incomingVersion <= 0L || aggregateId == null || aggregateId.isBlank()) {
            return;
        }
        Long lastVersion = store.findMaxProcessedAggregateVersion(consumerName, aggregateId);
        if (lastVersion != null && lastVersion > 0L && incomingVersion < lastVersion) {
            String message = OutOfOrderVersionException.MARKER
                    + " 旧版本事件不得覆盖聚合新状态 consumer=" + consumerName
                    + " aggregateType=" + envelope.aggregateType()
                    + " aggregateId=" + aggregateId
                    + " incomingVersion=" + incomingVersion
                    + " lastProcessedVersion=" + lastVersion
                    + " eventId=" + envelope.eventId()
                    + " eventType=" + envelope.eventType();
            log.warn("检测到乱序旧版本事件，业务 Handler 不予执行：{}", message);
            throw new OutOfOrderVersionException(message);
        }
    }

    private ConsumptionOutcome handleFailure(String consumerName, EventEnvelope envelope,
                                             RuntimeException failure, Instant now) {
        // 解包 EventHandlingException 的受检异常 cause，保留根因信息
        Throwable cause = failure.getCause() instanceof Exception ? failure.getCause() : failure;
        String error = cause.getClass().getSimpleName() + ": " + cause.getMessage();
        log.error("事件消费失败，转入重试台账 consumer={} eventId={} eventType={}",
                consumerName, envelope.eventId(), envelope.eventType(), cause);
        try {
            return new TransactionTemplate(transactionManager).execute(status -> {
                int prevAttempts = store.findRetryAttempts(consumerName, envelope.eventId()).orElse(0);
                int nextAttempt = prevAttempts + 1;
                int maxAttempts = properties.getRetry().getMaxAttempts();
                long delayMs = backoffPolicy.delayMillis(nextAttempt);
                Instant nextRetryAt = Instant.now().plusMillis(delayMs);
                String payload = codec.toJson(envelope);
                String exchange = TradeTopology.exchangeFor(envelope.eventType());
                String routingKey = TradeTopology.routingKeyFor(envelope.eventType());
                boolean dead = store.recordRetryFailure(consumerName, envelope, payload,
                        exchange, routingKey, error, maxAttempts, nextRetryAt, Instant.now());
                store.markInboxFailed(consumerName, envelope, error,
                        dead ? null : nextRetryAt, Instant.now());
                if (dead) {
                    log.error("事件重试已达上限 {} 次，进入应用层 DLQ consumer={} eventId={}",
                            maxAttempts, consumerName, envelope.eventId());
                    return ConsumptionOutcome.DEAD_LETTERED;
                }
                log.warn("事件安排第 {} 次重试，延迟 {}ms consumer={} eventId={}",
                        nextAttempt, delayMs, consumerName, envelope.eventId());
                return ConsumptionOutcome.RETRY_SCHEDULED;
            });
        } catch (RuntimeException txError) {
            // 台账本身不可用（如 DB 故障）时不能 ACK：向上抛出，由容器/HTTP 层拒绝并重投
            log.error("重试台账写入失败，消息将依赖 broker/HTTP 重投 eventId={}", envelope.eventId(), txError);
            throw failure;
        }
    }

    /** 把受检 Handler 异常包装为 RuntimeException 以进入事务回滚路径。 */
    public static final class EventHandlingException extends RuntimeException {
        public EventHandlingException(Exception cause) {
            super(cause);
        }
    }
}
