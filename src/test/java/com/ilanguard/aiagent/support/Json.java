package com.ilanguard.aiagent.support;

import java.util.ArrayList;
import java.util.List;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/** Dil modelinden gelen JSON'u okurken kullanılan küçük yardımcılar. Beklenmeyen tür hata fırlatmaz, boş döner. */
public final class Json {

    public static final JsonMapper MAPPER = JsonMapper.builder().build();

    private Json() {
    }

    /** Geçerli JSON değilse {@link RuntimeException} fırlatır. */
    public static JsonNode parse(String text) {
        return MAPPER.readTree(text);
    }

    public static String pretty(Object value) {
        return MAPPER.writerWithDefaultPrettyPrinter().writeValueAsString(value);
    }

    /** Alan metin değilse (yoksa, null ise, sayıysa) {@code null}. */
    public static String string(JsonNode node, String field) {
        JsonNode value = node.path(field);
        return value.isString() ? value.stringValue() : null;
    }

    /** Alan tam sayı değilse {@code null}. */
    public static Integer integer(JsonNode node, String field) {
        JsonNode value = node.path(field);
        return value.isIntegralNumber() ? Integer.valueOf(value.asInt()) : null;
    }

    public static boolean bool(JsonNode node, String field) {
        JsonNode value = node.path(field);
        return value.isBoolean() && value.booleanValue();
    }

    /** Alan dizi değilse boş liste; dizideki metin olmayan öğeler atlanır. */
    public static List<String> strings(JsonNode node, String field) {
        JsonNode value = node.path(field);
        if (!value.isArray()) {
            return List.of();
        }
        List<String> result = new ArrayList<>();
        for (JsonNode element : value) {
            if (element.isString()) {
                result.add(element.stringValue());
            }
        }
        return List.copyOf(result);
    }
}
