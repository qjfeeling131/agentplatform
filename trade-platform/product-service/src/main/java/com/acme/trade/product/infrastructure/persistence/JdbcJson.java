package com.acme.trade.product.infrastructure.persistence;

import com.acme.trade.shared.error.SystemException;
import com.acme.trade.shared.error.TradeErrorCode;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;

import java.util.List;
import java.util.Map;

/**
 * TEXT JSON 列与 JDK 集合之间的转换辅助（仅基础设施层使用 Jackson）。
 */
final class JdbcJson {

    private static final ObjectMapper MAPPER = new ObjectMapper();
    private static final TypeReference<Map<String, Object>> MAP_TYPE = new TypeReference<>() {
    };
    private static final TypeReference<List<Map<String, Object>>> MAP_LIST_TYPE = new TypeReference<>() {
    };

    private JdbcJson() {
    }

    static String write(Object value) {
        if (value == null) {
            return null;
        }
        try {
            return MAPPER.writeValueAsString(value);
        } catch (Exception e) {
            throw new SystemException(TradeErrorCode.SYSTEM_ERROR, "JSON 序列化失败", e);
        }
    }

    static Object read(String json) {
        if (json == null || json.isBlank()) {
            return null;
        }
        try {
            return MAPPER.readValue(json, Object.class);
        } catch (Exception e) {
            throw new SystemException(TradeErrorCode.SYSTEM_ERROR, "JSON 反序列化失败", e);
        }
    }

    static Map<String, Object> readMap(String json) {
        if (json == null || json.isBlank()) {
            return new java.util.LinkedHashMap<>();
        }
        try {
            return MAPPER.readValue(json, MAP_TYPE);
        } catch (Exception e) {
            throw new SystemException(TradeErrorCode.SYSTEM_ERROR, "JSON 对象反序列化失败", e);
        }
    }

    static List<Map<String, Object>> readMapList(String json) {
        if (json == null || json.isBlank()) {
            return List.of();
        }
        try {
            return MAPPER.readValue(json, MAP_LIST_TYPE);
        } catch (Exception e) {
            throw new SystemException(TradeErrorCode.SYSTEM_ERROR, "JSON 数组反序列化失败", e);
        }
    }
}
