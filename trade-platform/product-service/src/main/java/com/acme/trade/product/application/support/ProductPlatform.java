package com.acme.trade.product.application.support;

import com.acme.trade.shared.context.AppContext;
import com.acme.trade.shared.id.IdGenerator;
import com.acme.trade.shared.idempotency.IdempotencyRecord;
import com.acme.trade.shared.idempotency.IdempotencyStore;
import com.acme.trade.shared.outbox.OutboxMessage;
import com.acme.trade.shared.outbox.OutboxStore;
import com.acme.trade.shared.util.Hashing;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.stereotype.Component;

import java.time.Clock;
import java.time.Instant;
import java.util.Map;
import java.util.Optional;

/**
 * 商品中心应用层公共支撑：业务 ID 生成、时间、幂等记录、Outbox 追加与 JSON 序列化。
 *
 * <p>所有方法均在调用方的 Spring 事务内参与同一本地事务（存储组件不自行开新事务）。</p>
 */
@Component
public class ProductPlatform {

    private final IdGenerator idGenerator;
    private final Clock clock;
    private final IdempotencyStore idempotencyStore;
    private final OutboxStore outboxStore;
    private final ObjectMapper objectMapper;

    public ProductPlatform(IdGenerator idGenerator,
                           Clock clock,
                           IdempotencyStore idempotencyStore,
                           OutboxStore outboxStore,
                           ObjectMapper objectMapper) {
        this.idGenerator = idGenerator;
        this.clock = clock;
        this.idempotencyStore = idempotencyStore;
        this.outboxStore = outboxStore;
        this.objectMapper = objectMapper;
    }

    public String newId(String prefix) {
        return idGenerator.next(prefix);
    }

    public Instant now() {
        return clock.instant();
    }

    /**
     * 对规范化后的命令对象计算请求指纹（与原始字节指纹二选一；商品创建使用原始 body 指纹）。
     */
    public String hashCanonical(Object command) {
        try {
            return Hashing.sha256Hex(objectMapper.writeValueAsString(command));
        } catch (Exception e) {
            throw new IllegalStateException("请求指纹计算失败", e);
        }
    }

    public String hashRaw(String rawBody) {
        return Hashing.sha256Hex(rawBody == null ? "" : rawBody);
    }

    public Optional<IdempotencyRecord> findIdempotency(String scope, AppContext ctx, String key) {
        if (key == null || key.isBlank()) {
            return Optional.empty();
        }
        return idempotencyStore.find(scope, ctx.appId(), ctx.tenantId(), key);
    }

    public void saveIdempotency(String scope, AppContext ctx, String key,
                                String requestHash, String resourceNo) {
        if (key == null || key.isBlank()) {
            return;
        }
        idempotencyStore.save(new IdempotencyRecord(
                scope, ctx.appId(), ctx.tenantId(), key, requestHash, resourceNo, now()));
    }

    /**
     * 在当前事务内追加一条 Outbox 事件。
     */
    public void appendEvent(AppContext ctx, String aggregateType, String aggregateId,
                            String eventType, Map<String, Object> payload) {
        Instant now = now();
        Map<String, Object> body = new java.util.LinkedHashMap<>();
        body.put("eventId", newId("EVT"));
        body.put("eventType", eventType);
        body.put("occurredAt", now.toString());
        body.put("appId", ctx.appId());
        body.put("tenantId", ctx.tenantId());
        body.put("aggregateType", aggregateType);
        body.put("aggregateId", aggregateId);
        if (payload != null) {
            body.putAll(payload);
        }
        String json;
        try {
            json = objectMapper.writeValueAsString(body);
        } catch (Exception e) {
            throw new IllegalStateException("Outbox 事件序列化失败: " + eventType, e);
        }
        OutboxMessage message = new OutboxMessage(
                (String) body.get("eventId"), aggregateType, aggregateId, eventType, json, now);
        outboxStore.append(message);
    }

    public String toJson(Object value) {
        try {
            return objectMapper.writeValueAsString(value);
        } catch (Exception e) {
            throw new IllegalStateException("JSON 序列化失败", e);
        }
    }

    public ObjectMapper objectMapper() {
        return objectMapper;
    }
}
