package io.lrsoftwares.context;
import tools.jackson.databind.JsonNode;

/** Validação do envelope MCP, preservando limites e mensagens existentes. */
final class PayloadFields {
    private PayloadFields() {}
    static String field(JsonNode payload, String name, int max, boolean required) {
        JsonNode node = payload.get(name);
        if (node == null && !required) return "";
        if (node == null || !node.isTextual()) throw ApiError.invalid("invalid " + name);
        String value = node.textValue();
        if (value.codePointCount(0, value.length()) > max || (required && value.isBlank())) {
            throw ApiError.invalid("invalid " + name);
        }
        return value;
    }

    static boolean enabled(JsonNode payload, String name) {
        return payload.path(name).isBoolean() && payload.path(name).booleanValue();
    }

}
