package io.lrsoftwares.context;

import tools.jackson.core.JacksonException;
import tools.jackson.databind.ObjectMapper;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;

/**
 * Operações determinísticas de texto e chaves usadas pela API.
 *
 * <p>Os métodos são chamados diretamente, inclusive pelos testes unitários, sem
 * precisar subir o servidor Quarkus ou abrir conexões externas.
 */
final class Core {
    private static final String WORD = "[\\p{L}\\p{N}_]";
    private static final Pattern TOKENS = Pattern.compile(WORD + "+");
    private static final Pattern SECRET = Pattern.compile(
            "(?i)(authorization\\s*[:=]\\s*(?:bearer\\s+|basic\\s+)?|(?:password|passwd|secret|token|api[_-]?key|client[_-]?secret|cookie)\\s*[:=]\\s*)[^\\s,;]+",
            Pattern.UNICODE_CHARACTER_CLASS);
    private static final Pattern JWT = Pattern.compile("\\beyJ[A-Za-z0-9_-]+\\.[A-Za-z0-9_-]+\\.[A-Za-z0-9_-]+\\b");
    private static final Pattern EMAIL = Pattern.compile("\\b[\\p{L}\\p{N}_.+-]+@[\\p{L}\\p{N}_.-]+\\.[A-Za-z]{2,}\\b");
    private static final Pattern CPF = Pattern.compile("\\b(?:\\d{3}\\.\\d{3}\\.\\d{3}-\\d{2}|\\d{11})\\b");
    private static final Pattern ALERT = Pattern.compile("error|exception|fatal|warn|caused by|failed|timeout", Pattern.CASE_INSENSITIVE);
    private static final Pattern TIME = Pattern.compile(
            "\\b\\d{4}-\\d{2}-\\d{2}[T ]\\d{2}:\\d{2}:\\d{2}(?:[.,]\\d+)?(?:Z|[+-]\\d{2}:\\d{2})?");
    private static final Pattern ID = Pattern.compile("\\b[0-9a-fA-F]{16,}\\b");
    private static final Pattern LINE_END = Pattern.compile("\\r\\n|[\\n\\r\\u000B\\u000C\\u001C-\\u001E\\u0085\\u2028\\u2029]");
    private static final Map<Integer, String> CASE_FOLD = loadCaseFold();

    private Core() {}

    static String json(ObjectMapper mapper, Object value) {
        try {
            return mapper.writeValueAsString(value);
        } catch (JacksonException e) {
            throw new IllegalArgumentException("Unserializable value", e);
        }
    }

    static String digest(ObjectMapper mapper, Object value) {
        return HexFormat.of().formatHex(sha256().digest(json(mapper, value).getBytes(StandardCharsets.UTF_8)));
    }

    static String evidenceKey(ObjectMapper mapper, String command, String environment, String workspace) {
        return digest(mapper, List.of(command, environment, workspace));
    }

    static double[] hashedVector(String text) {
        var folded = new StringBuilder(text.length());
        text.codePoints().forEach(cp -> {
            var replacement = CASE_FOLD.get(cp);
            if (replacement == null) folded.appendCodePoint(cp);
            else folded.append(replacement);
        });
        var digest = sha256();
        var values = new double[384];
        var tokens = TOKENS.matcher(folded);
        while (tokens.find()) {
            byte[] hash = digest.digest(tokens.group().getBytes(StandardCharsets.UTF_8));
            int index = (int) (Integer.toUnsignedLong(ByteBuffer.wrap(hash).getInt()) % values.length);
            values[index] += (hash[4] & 1) == 0 ? -1 : 1;
        }
        double sum = 0;
        for (double value : values) sum += value * value;
        if (sum == 0) {
            values[0] = 1;
            return values;
        }
        double norm = Math.sqrt(sum);
        for (int i = 0; i < values.length; i++) values[i] /= norm;
        return values;
    }

    private static MessageDigest sha256() {
        try {
            return MessageDigest.getInstance("SHA-256");
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    private static Map<Integer, String> loadCaseFold() {
        var folds = new HashMap<Integer, String>();
        try (var reader = new BufferedReader(new InputStreamReader(
                Core.class.getResourceAsStream("/case-folding-15.0.txt"), StandardCharsets.UTF_8))) {
            for (String line; (line = reader.readLine()) != null; ) {
                String[] fields = line.split("#", 2)[0].split(";");
                if (fields.length < 3 || !List.of("C", "F").contains(fields[1].strip())) continue;
                var replacement = new StringBuilder();
                for (String cp : fields[2].strip().split(" ")) replacement.appendCodePoint(Integer.parseInt(cp, 16));
                folds.put(Integer.parseInt(fields[0], 16), replacement.toString());
            }
            return Map.copyOf(folds);
        } catch (java.io.IOException e) {
            throw new IllegalStateException("Could not read Unicode case folding data", e);
        }
    }

    static String redact(String text) {
        String masked = SECRET.matcher(text).replaceAll("$1[REDACTED]");
        masked = JWT.matcher(masked).replaceAll("[JWT]");
        masked = EMAIL.matcher(masked).replaceAll("[EMAIL]");
        return CPF.matcher(masked).replaceAll("[ID]");
    }

    static String truncate(String text, int limit) {
        int count = text.codePointCount(0, text.length());
        return count <= limit ? text : text.substring(0, text.offsetByCodePoints(0, limit));
    }

    static Map<String, Object> compactLogs(String text) {
        var lines = LINE_END.split(text, -1);
        int lineCount = lines.length - (lines[lines.length - 1].isEmpty() ? 1 : 0);
        var groups = new LinkedHashMap<String, Integer>();
        int matching = 0;
        for (int i = 0; i < lineCount; i++) {
            if (!ALERT.matcher(lines[i]).find()) continue;
            matching++;
            String line = TIME.matcher(redact(lines[i])).replaceAll("<time>");
            String sample = truncate(ID.matcher(line).replaceAll("<id>"), 400);
            groups.merge(sample, 1, Integer::sum);
        }
        var samples = groups.entrySet().stream()
                .sorted(Map.Entry.comparingByValue(Comparator.reverseOrder())).limit(12)
                .map(e -> Map.of("sample", e.getKey(), "count", e.getValue())).toList();
        return Map.of("lines", lineCount, "matching_lines", matching, "distinct_groups", groups.size(),
                "groups", samples, "truncated", groups.size() > 12,
                "redaction", "best_effort; send only approved sanitized data");
    }
}
