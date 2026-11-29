package com.sharkbuz.shared;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;

/** Small JSON helper for snapshots and event payloads. */
public final class Json {
    public static final ObjectMapper MAPPER = new ObjectMapper()
            .registerModule(new JavaTimeModule())
            .disable(SerializationFeature.WRITE_DATES_AS_TIMESTAMPS)
            .disable(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES);

    private Json() {
    }

    public static String write(Object value) {
        try {
            return value == null ? null : MAPPER.writeValueAsString(value);
        } catch (Exception e) {
            throw new IllegalStateException("JSON serialisation failed", e);
        }
    }

    public static <T> T read(String json, Class<T> type) {
        try {
            return json == null || json.isBlank() ? null : MAPPER.readValue(json, type);
        } catch (Exception e) {
            throw new IllegalStateException("JSON parse failed", e);
        }
    }

    public static <T> T read(String json, TypeReference<T> type) {
        try {
            return json == null || json.isBlank() ? null : MAPPER.readValue(json, type);
        } catch (Exception e) {
            throw new IllegalStateException("JSON parse failed", e);
        }
    }
}
