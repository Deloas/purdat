package com.maz.rehearsal.common.util;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;

import java.util.TreeMap;

/** JSON 工具：报告序列化 + 指纹用 canonical JSON（键排序，排除易变字段由调用方保证）。 */
public final class Json {
    private Json() {}

    private static final ObjectMapper MAPPER = new ObjectMapper()
            .registerModule(new JavaTimeModule())
            .disable(SerializationFeature.WRITE_DATES_AS_TIMESTAMPS)
            .disable(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES)
            .setSerializationInclusion(JsonInclude.Include.ALWAYS);

    /** 指纹 canonical mapper：Map 键按字典序输出，保证两次运行字节一致。 */
    private static final ObjectMapper CANONICAL = new ObjectMapper()
            .registerModule(new JavaTimeModule())
            .configure(SerializationFeature.ORDER_MAP_ENTRIES_BY_KEYS, true)
            .configure(SerializationFeature.WRITE_DATES_AS_TIMESTAMPS, false);

    public static ObjectMapper mapper() {
        return MAPPER;
    }

    public static String toJson(Object value) {
        try {
            return MAPPER.writerWithDefaultPrettyPrinter().writeValueAsString(value);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("serialize report failed", e);
        }
    }

    public static String toCompactJson(Object value) {
        try {
            return MAPPER.writeValueAsString(value);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("serialize json failed", e);
        }
    }

    /** 先转成 TreeMap/排序结构再序列化，保证 canonical。 */
    public static String toCanonicalJson(Object value) {
        try {
            Object tree = CANONICAL.convertValue(value, Object.class);
            sortMaps(tree);
            return CANONICAL.writeValueAsString(tree);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("canonical json failed", e);
        }
    }

    @SuppressWarnings("unchecked")
    private static Object sortMaps(Object node) {
        if (node instanceof java.util.Map<?, ?> map) {
            TreeMap<String, Object> sorted = new TreeMap<>();
            map.forEach((k, v) -> sorted.put(String.valueOf(k), sortMaps(v)));
            return sorted;
        }
        if (node instanceof java.util.List<?> list) {
            list.forEach(Json::sortMaps);
        }
        return node;
    }
}
