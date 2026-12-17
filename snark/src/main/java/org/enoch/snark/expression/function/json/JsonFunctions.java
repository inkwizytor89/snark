package org.enoch.snark.expression.function.json;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;

import java.util.ArrayList;
import java.util.List;

public final class JsonFunctions {

    private static final ObjectMapper OBJECT_MAPPER = new ObjectMapper()
            .registerModule(new JavaTimeModule())
            .disable(SerializationFeature.WRITE_DATES_AS_TIMESTAMPS);

    private JsonFunctions() {
    }

    public static String toJson(Object value) {
        try {
            return OBJECT_MAPPER.writeValueAsString(value);
        } catch (JsonProcessingException e) {
            throw new IllegalArgumentException("Failed to serialize expression result as JSON", e);
        }
    }

    public static Object jsonField(String json, String fieldName) {
        if (json == null || json.isBlank()) {
            throw new IllegalArgumentException("json must not be null or blank");
        }
        if (fieldName == null || fieldName.isBlank()) {
            throw new IllegalArgumentException("fieldName must not be null or blank");
        }

        try {
            JsonNode root = OBJECT_MAPPER.readTree(json);
            if (root.isObject()) {
                return readField(root, fieldName);
            }
            if (root.isArray()) {
                List<Object> values = new ArrayList<>(root.size());
                for (JsonNode item : root) {
                    if (!item.isObject()) {
                        throw new IllegalArgumentException("JSON array items must be objects");
                    }
                    values.add(readField(item, fieldName));
                }
                return values;
            }
            throw new IllegalArgumentException("JSON value must be an object or an array of objects");
        } catch (JsonProcessingException e) {
            throw new IllegalArgumentException("Invalid JSON", e);
        }
    }

    private static Object readField(JsonNode object, String fieldName) {
        JsonNode value = object.get(fieldName);
        if (value == null) {
            throw new IllegalArgumentException("JSON object does not contain field: " + fieldName);
        }
        return OBJECT_MAPPER.convertValue(value, Object.class);
    }
}
