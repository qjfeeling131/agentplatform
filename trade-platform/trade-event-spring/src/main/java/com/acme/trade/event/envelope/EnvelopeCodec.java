package com.acme.trade.event.envelope;

import com.acme.trade.shared.event.EventEnvelope;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;

import java.time.Instant;

/**
 * {@link EventEnvelope} 与 JSON 互转，并兼容 V1 的“裸领域事件”扁平载荷。
 *
 * <p>识别规则：JSON 同时含 {@code eventId} 与 {@code data} 对象且带有 {@code eventVersion}
 * 视为 V1.1 Envelope；否则按旧格式包装——eventType/source 由调用方从消息头或 Outbox 列提供，
 * 原始 JSON 原样放入 {@code data}，保证旧内部 HTTP 通道平滑过渡。</p>
 */
public final class EnvelopeCodec {

    private final ObjectMapper objectMapper;

    public EnvelopeCodec() {
        this(defaultMapper());
    }

    public EnvelopeCodec(ObjectMapper objectMapper) {
        this.objectMapper = objectMapper == null ? defaultMapper() : objectMapper;
    }

    private static ObjectMapper defaultMapper() {
        ObjectMapper mapper = new ObjectMapper();
        mapper.registerModule(new JavaTimeModule());
        return mapper;
    }

    public String toJson(EventEnvelope envelope) {
        try {
            ObjectNode root = objectMapper.createObjectNode();
            root.put("eventId", envelope.eventId());
            root.put("eventType", envelope.eventType());
            root.put("eventVersion", envelope.eventVersion());
            putNullable(root, "source", envelope.source());
            putNullable(root, "tenantId", envelope.tenantId());
            putNullable(root, "appId", envelope.appId());
            putNullable(root, "aggregateType", envelope.aggregateType());
            putNullable(root, "aggregateId", envelope.aggregateId());
            root.put("aggregateVersion", envelope.aggregateVersion());
            if (envelope.occurredAt() != null) {
                root.put("occurredAt", envelope.occurredAt().toString());
            }
            if (envelope.publishedAt() != null) {
                root.put("publishedAt", envelope.publishedAt().toString());
            }
            putNullable(root, "traceId", envelope.traceId());
            putNullable(root, "correlationId", envelope.correlationId());
            putNullable(root, "causationId", envelope.causationId());
            if (envelope.dataJson() != null && !envelope.dataJson().isBlank()) {
                JsonNode data = objectMapper.readTree(envelope.dataJson());
                root.set("data", data);
            } else {
                root.putObject("data");
            }
            return objectMapper.writeValueAsString(root);
        } catch (Exception e) {
            throw new IllegalArgumentException("Envelope 序列化失败 eventId=" + envelope.eventId(), e);
        }
    }

    /**
     * 严格解析 Envelope JSON；失败抛出 IllegalArgumentException（调用方按毒消息处理）。
     */
    public EventEnvelope fromJson(String json) {
        try {
            JsonNode root = objectMapper.readTree(json);
            if (root == null || !root.isObject()) {
                throw new IllegalArgumentException("Envelope 必须是 JSON 对象");
            }
            JsonNode dataNode = root.get("data");
            String dataJson = dataNode == null || dataNode.isNull() ? "{}" : objectMapper.writeValueAsString(dataNode);
            return EventEnvelope.builder()
                    .eventId(text(root, "eventId"))
                    .eventType(text(root, "eventType"))
                    .eventVersion(root.path("eventVersion").asInt(1))
                    .source(text(root, "source"))
                    .tenantId(text(root, "tenantId"))
                    .appId(text(root, "appId"))
                    .aggregateType(text(root, "aggregateType"))
                    .aggregateId(text(root, "aggregateId"))
                    .aggregateVersion(root.path("aggregateVersion").asLong(0L))
                    .occurredAt(instant(root, "occurredAt"))
                    .publishedAt(instant(root, "publishedAt"))
                    .traceId(text(root, "traceId"))
                    .correlationId(text(root, "correlationId"))
                    .causationId(text(root, "causationId"))
                    .dataJson(dataJson)
                    .build();
        } catch (IllegalArgumentException e) {
            throw e;
        } catch (Exception e) {
            throw new IllegalArgumentException("Envelope 反序列化失败", e);
        }
    }

    /**
     * 解析入站消息，兼容旧扁平载荷。
     *
     * @param rawBody            原始请求/消息体
     * @param fallbackEventId    旧格式下从头部获得的 eventId（可空则尝试从载荷读取）
     * @param fallbackEventType  旧格式下从头部获得的 eventType（必填）
     * @param source             来源服务
     */
    public EventEnvelope decodeIncoming(String rawBody, String fallbackEventId,
                                        String fallbackEventType, String source) {
        try {
            JsonNode root = objectMapper.readTree(rawBody);
            if (root != null && root.isObject()
                    && root.has("eventId") && root.has("data") && root.path("eventVersion").isInt()) {
                return fromJson(rawBody);
            }
            // 旧扁平领域事件：原样作为 data，元数据从字段/头部补齐
            String eventId = firstNonBlank(text(root, "eventId"), fallbackEventId);
            String eventType = firstNonBlank(text(root, "eventType"), fallbackEventType);
            String appId = text(root, "appId");
            String tenantId = text(root, "tenantId");
            String aggregateType = inferAggregateType(eventType, text(root, "refundNo"));
            String aggregateId = resolveAggregateId(root, eventType, eventId);
            Instant occurredAt = instant(root, "occurredAt");
            if (occurredAt == null) {
                occurredAt = Instant.now();
            }
            return EventEnvelope.builder()
                    .eventId(eventId)
                    .eventType(eventType)
                    .eventVersion(1)
                    .source(source)
                    .tenantId(tenantId)
                    .appId(appId)
                    .aggregateType(aggregateType)
                    .aggregateId(aggregateId)
                    .aggregateVersion(0L)
                    .occurredAt(occurredAt)
                    .dataJson(rawBody)
                    .build();
        } catch (IllegalArgumentException e) {
            throw e;
        } catch (Exception e) {
            throw new IllegalArgumentException("入站事件无法解析", e);
        }
    }

    /**
     * 按事件类型选择聚合 Id：支付事件取 paymentNo，退款事件取 refundNo，订单事件取 orderNo，
     * 避免支付/退款载荷同时携带多个业务号时选错聚合。
     */
    private static String resolveAggregateId(JsonNode root, String eventType, String eventId) {
        String orderNo = text(root, "orderNo");
        String paymentNo = text(root, "paymentNo");
        String refundNo = text(root, "refundNo");
        if (eventType != null) {
            if (eventType.startsWith("refund.") && refundNo != null) {
                return refundNo;
            }
            if (eventType.startsWith("payment.") && paymentNo != null) {
                return paymentNo;
            }
            if (eventType.startsWith("order.") && orderNo != null) {
                return orderNo;
            }
        }
        return firstNonBlank(refundNo, paymentNo, orderNo, eventId);
    }

    private static String inferAggregateType(String eventType, String refundNo) {
        if (eventType != null) {
            if (eventType.startsWith("order.")) {
                return "ORDER";
            }
            if (eventType.startsWith("refund.")) {
                return "REFUND";
            }
            if (eventType.startsWith("payment.")) {
                return "PAYMENT";
            }
        }
        return refundNo != null ? "REFUND" : "UNKNOWN";
    }

    private static void putNullable(ObjectNode node, String field, String value) {
        if (value != null) {
            node.put(field, value);
        }
    }

    private static String text(JsonNode node, String field) {
        JsonNode v = node.get(field);
        return v == null || v.isNull() ? null : v.asText();
    }

    private static Instant instant(JsonNode node, String field) {
        String v = text(node, field);
        if (v == null || v.isBlank()) {
            return null;
        }
        try {
            return Instant.parse(v);
        } catch (Exception e) {
            return null;
        }
    }

    private static String firstNonBlank(String... values) {
        for (String v : values) {
            if (v != null && !v.isBlank()) {
                return v;
            }
        }
        return null;
    }
}
