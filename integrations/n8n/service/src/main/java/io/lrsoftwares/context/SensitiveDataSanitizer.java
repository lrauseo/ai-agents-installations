package io.lrsoftwares.context;

import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.ObjectNode;
import tools.jackson.databind.node.StringNode;

import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * Redação determinística antes de embeddings e persistência. Não é anonimização completa.
 * Nunca usa um LLM nem mantém um mapa que permita recuperar os valores originais.
 */
@ApplicationScoped
class SensitiveDataSanitizer {
    static final String POLICY = "sensitive-data-v1";
    private static final String KEYS = "authorization|proxy-authorization|password|passwd|senha|secret|"
            + "(?:[a-z0-9]+[_-])?(?:access[_-]?token|refresh[_-]?token|token|api[_-]?key|client[_-]?secret)|"
            + "cookie|set-cookie|cpf|cnpj|email|e-mail|telefone|phone|nome|name|address|endereco|endereço";
    // Primeiro captura strings completas com escapes; só depois considera valores sem aspas.
    private static final Pattern ASSIGNMENT = Pattern.compile(
            "(?iu)((?<![\\p{L}\\p{N}_-])[\"']?(?:" + KEYS + ")[\"']?\\s*[:=]\\s*(?:(?:bearer|basic)\\s+)?)"
                    + "(?:\"(?:\\\\.|[^\"\\\\])*\"|'(?:\\\\.|[^'\\\\])*'|[^\\s,;}]+)");
    private static final Pattern HEADER = Pattern.compile(
            "(?im)((?:proxy-authorization|authorization|set-cookie|cookie)\\s*:\\s*)[^\\r\\n]+");
    private static final Pattern CLI = Pattern.compile(
            "(?iu)((?:--(?:password|passwd|senha|token|api-key|client-secret)|-D(?:password|secret|token))"
                    + "(?:\\s+|=))(?:\"(?:\\\\.|[^\"\\\\])*\"|'(?:\\\\.|[^'\\\\])*'|[^\\s]+)");
    private static final Pattern URL_CREDENTIAL = Pattern.compile("(?i)([a-z][a-z0-9+.-]*://)[^\\s/@]+@");
    private static final Pattern JWT = Pattern.compile("\\beyJ[A-Za-z0-9_-]+\\.[A-Za-z0-9_-]+\\.[A-Za-z0-9_-]+\\b");
    private static final Pattern PROVIDER_TOKEN = Pattern.compile("\\b(?:gh[pousr]_[A-Za-z0-9]{20,}|github_pat_[A-Za-z0-9_]{20,}|sk-[A-Za-z0-9_-]{20,})\\b");
    private static final Pattern EMAIL = Pattern.compile("\\b[\\p{L}\\p{N}_.+-]+@[\\p{L}\\p{N}_.-]+\\.[A-Za-z]{2,}\\b");
    private static final Pattern CNPJ = Pattern.compile("(?<![\\p{L}\\p{N}_])(?:\\d{2}\\.\\d{3}\\.\\d{3}/\\d{4}-\\d{2}|\\d{14})(?![\\p{L}\\p{N}_])");
    private static final Pattern CPF = Pattern.compile("(?<![\\p{L}\\p{N}_])(?:\\d{3}\\.\\d{3}\\.\\d{3}-\\d{2}|\\d{11})(?![\\p{L}\\p{N}_])");
    private static final Pattern PHONE = Pattern.compile("(?<![\\p{L}\\p{N}_])(?:\\+55\\s*)?(?:\\(\\d{2}\\)|\\d{2})\\s*9?\\d{4}[- ]\\d{4}(?!\\d)");
    private static final Pattern PRIVATE_KEY = Pattern.compile("(?i)-----BEGIN (?:[A-Z0-9]+ )*PRIVATE KEY-----");
    private static final Pattern DUMP = Pattern.compile("(?im)^\\s*(?:--\\s*(?:PostgreSQL database dump|MySQL dump)|"
            + "COPY\\s+[^\\r\\n]+\\s+FROM\\s+stdin\\s*;|PGDMP)");
    private static final Set<String> PERSONAL = Set.of("name", "nome", "fullname", "firstname", "lastname",
            "username", "address", "endereco", "endereço", "email", "telefone", "phone", "cpf", "cnpj");

    private final ObjectMapper mapper;

    @Inject
    SensitiveDataSanitizer(ObjectMapper mapper) { this.mapper = mapper; }

    record Result(JsonNode payload, Map<String, Object> audit) {}

    Result sanitize(JsonNode payload) {
        rejectProhibited(payload, 0);
        var counts = new LinkedHashMap<String, Integer>();
        JsonNode safe = visit(payload, counts, 0);
        return new Result(safe, Map.of("policy", POLICY, "replacements", Map.copyOf(counts)));
    }

    /** Identificadores são rejeitados em vez de mascarados, evitando colisões de registros. */
    static String identifier(String value) {
        String safe = redact(value);
        if (!safe.equals(value)) throw ApiError.invalid("sensitive data in record identifier");
        return value;
    }

    private void rejectProhibited(JsonNode node, int depth) {
        if (depth > 32) throw ApiError.invalid("sanitization nesting limit");
        if (node.isTextual()) rejectProhibited(node.textValue());
        else if ((node.isArray() || node.isObject())) for (JsonNode child : node) rejectProhibited(child, depth + 1);
    }

    private static void rejectProhibited(String text) {
        if (PRIVATE_KEY.matcher(text).find() || DUMP.matcher(text).find()) {
            throw ApiError.invalid("private key or database dump rejected");
        }
    }

    private JsonNode visit(JsonNode node, Map<String, Integer> counts, int depth) {
        if (depth > 32) throw ApiError.invalid("sanitization nesting limit");
        if (node.isObject()) {
            ObjectNode result = mapper.createObjectNode();
            for (var field : node.properties()) {
                String key = field.getKey();
                // A própria chave de um objeto JSON também pode conter um e-mail ou credencial.
                String safeKey = text(key, counts);
                if (result.has(safeKey)) throw ApiError.invalid("sanitized JSON field collision");
                if (sensitiveField(key) && !field.getValue().isNull()) {
                    count(counts, "sensitive_field");
                    result.put(safeKey, "[REDACTED]");
                } else result.set(safeKey, visit(field.getValue(), counts, depth + 1));
            }
            return result;
        }
        if (node.isArray()) {
            ArrayNode result = mapper.createArrayNode();
            for (JsonNode child : node) result.add(visit(child, counts, depth + 1));
            return result;
        }
        if (node.isTextual()) {
            String original = node.textValue();
            String stripped = original.stripLeading();
            if (stripped.startsWith("{") || stripped.startsWith("[")) {
                JsonNode nested = null;
                try (var parser = mapper.createParser(original)) {
                    nested = mapper.readTree(parser);
                    if (parser.nextToken() != null) nested = null;
                }
                catch (RuntimeException ignored) { /* Texto não JSON continua pelo filtro textual. */ }
                if (nested != null && (nested.isArray() || nested.isObject())) {
                    rejectProhibited(nested, depth + 1);
                    return StringNode.valueOf(Core.json(mapper, visit(nested, counts, depth + 1)));
                }
            }
            return StringNode.valueOf(text(original, counts));
        }
        return node;
    }

    private static boolean sensitiveField(String name) {
        String normalized = name.toLowerCase(Locale.ROOT).replaceAll("[_\\-\\s]", "");
        return PERSONAL.contains(normalized) || normalized.endsWith("password") || normalized.endsWith("passwd")
                || normalized.endsWith("secret") || normalized.endsWith("token") || normalized.endsWith("apikey")
                || Set.of("authorization", "proxyauthorization", "cookie", "setcookie", "senha").contains(normalized);
    }

    static String redact(String text) {
        rejectProhibited(text);
        return text(text, new LinkedHashMap<>());
    }

    private static String text(String value, Map<String, Integer> counts) {
        rejectProhibited(value);
        String safe = replace(HEADER, value, "$1[REDACTED]", "header", counts);
        safe = replace(CLI, safe, "$1[REDACTED]", "credential", counts);
        safe = replace(ASSIGNMENT, safe, "$1[REDACTED]", "credential", counts);
        safe = replace(URL_CREDENTIAL, safe, "$1[REDACTED]@", "url_credential", counts);
        safe = replace(JWT, safe, "[JWT]", "jwt", counts);
        safe = replace(PROVIDER_TOKEN, safe, "[REDACTED]", "provider_token", counts);
        safe = replace(EMAIL, safe, "[EMAIL]", "email", counts);
        safe = replace(CNPJ, safe, "[CNPJ]", "cnpj", counts);
        safe = replace(CPF, safe, "[ID]", "cpf", counts);
        return replace(PHONE, safe, "[PHONE]", "phone", counts);
    }

    private static String replace(Pattern pattern, String input, String replacement,
                                  String type, Map<String, Integer> counts) {
        var matcher = pattern.matcher(input);
        return matcher.replaceAll(match -> {
            count(counts, type);
            // Grupos são tratados explicitamente para não interpretar $ ou barras do conteúdo.
            return java.util.regex.Matcher.quoteReplacement(
                    replacement.startsWith("$1") ? match.group(1) + replacement.substring(2) : replacement);
        });
    }

    private static void count(Map<String, Integer> counts, String type) { counts.merge(type, 1, Integer::sum); }
}
