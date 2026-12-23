package com.acme.trade.event.dlq;

import com.acme.trade.event.publish.EventBusPublisher;
import com.acme.trade.event.store.DeadLetterRow;
import com.acme.trade.event.store.EventBusJdbcStore;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

/**
 * 应用层死信审计与人工重放（V1.1 §5.4、§9.3）。
 *
 * <p>重放沿用原 event_id 与原 exchange/routing-key；消费侧 Inbox 唯一约束保证
 * 即使死信对应的业务效果此前已部分发生，重放也不会重复记账。</p>
 */
public class DeadLetterReplayService {

    private static final Logger log = LoggerFactory.getLogger(DeadLetterReplayService.class);

    private final EventBusJdbcStore store;
    private final EventBusPublisher publisher;

    public DeadLetterReplayService(EventBusJdbcStore store, EventBusPublisher publisher) {
        this.store = store;
        this.publisher = publisher;
    }

    public List<DeadLetterRow> list(String status, int limit) {
        return store.listDeadLetters(status, Math.max(1, Math.min(limit, 500)));
    }

    public Optional<DeadLetterRow> find(long id) {
        return store.findDeadLetter(id);
    }

    /**
     * @return 重放成功后的死信行；死信不存在或当前无 MQ 发布器时返回 empty
     */
    public Optional<DeadLetterRow> replay(long id, String replayedBy) {
        DeadLetterRow row = store.findDeadLetter(id).orElse(null);
        if (row == null) {
            return Optional.empty();
        }
        if (publisher == null) {
            throw new IllegalStateException("当前传输模式不支持死信重放（缺少 EventBusPublisher）");
        }
        try {
            publisher.publish(row.exchangeName(), row.routingKey(), row.envelopePayload());
        } catch (Exception e) {
            throw new IllegalStateException("死信重放发布失败 id=" + id + " eventId=" + row.eventId(), e);
        }
        store.markDeadLetterReplayed(id, replayedBy == null ? "ops" : replayedBy, Instant.now());
        log.warn("死信已人工重放 id={} eventId={} by={}", id, row.eventId(), replayedBy);
        return store.findDeadLetter(id);
    }
}
