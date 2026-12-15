package com.acme.trade.payment.infrastructure.config;

import com.acme.trade.shared.error.SystemException;
import com.acme.trade.shared.error.TradeErrorCode;
import com.acme.trade.shared.outbox.DomainEventSerializer;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;

import java.util.Objects;

/**
 * 基于 Jackson 的领域事件序列化实现。
 */
public class JacksonDomainEventSerializer implements DomainEventSerializer {

    private final ObjectMapper objectMapper;

    public JacksonDomainEventSerializer(ObjectMapper objectMapper) {
        this.objectMapper = Objects.requireNonNull(objectMapper, "objectMapper 不能为空");
    }

    @Override
    public String serialize(Object event) {
        try {
            return objectMapper.writeValueAsString(event);
        } catch (JsonProcessingException e) {
            throw new SystemException(TradeErrorCode.SYSTEM_ERROR, "领域事件序列化失败", e);
        }
    }

    @Override
    public <T> T deserialize(String payload, Class<T> type) {
        try {
            return objectMapper.readValue(payload, type);
        } catch (JsonProcessingException e) {
            throw new SystemException(TradeErrorCode.SYSTEM_ERROR, "领域事件反序列化失败: " + type.getSimpleName(), e);
        }
    }
}
