package io.lrsoftwares.context;

import tools.jackson.databind.JsonNode;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.ObjectMapper;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;

import java.io.IOException;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.sql.SQLException;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

/**
 * Integrações HTTP opcionais para metadados, logs e embeddings.
 *
 * <p>O Quarkus gerencia este bean via CDI e injeta o ObjectMapper. As chamadas
 * externas usam o HttpClient do Java, reaproveitado pelas operações do bean.
 */
@ApplicationScoped
class Adapters {
    private static final Pattern REVISION = Pattern.compile("[a-fA-F0-9]{40,64}");
    private static final Pattern GITHUB_REPO = Pattern.compile("[a-zA-Z0-9_.-]+/[a-zA-Z0-9_.-]+");
    private static final Pattern LOKI_LABEL = Pattern.compile("[a-zA-Z_][a-zA-Z0-9_]*");
    private static final int RESPONSE_LIMIT = 2_000_000;

    private final ObjectMapper mapper;
    private final HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5))
            .followRedirects(HttpClient.Redirect.NEVER).build();
    private final String ollama = base("OLLAMA_URL");
    private final String model = System.getenv().getOrDefault("OLLAMA_MODEL", "nomic-embed-text");
    private final String githubToken = env("GITHUB_TOKEN");
    private final String gitlabToken = env("GITLAB_TOKEN");
    private final String gitlab = base("GITLAB_API_URL");
    private final String lokiToken = env("LOKI_TOKEN");
    private final String loki = base("LOKI_URL");

    @Inject
    Adapters(ObjectMapper mapper) {
        this.mapper = mapper;
    }

    String modelId() {
        return ollama.isEmpty() ? "hash384-v1" : "ollama:" + model;
    }

    double[] vector(String text) {
        if (ollama.isEmpty()) return Core.hashedVector(text);
        try {
            var request = request(ollama + "/api/embed", 30, Map.of("Content-Type", "application/json"))
                    .POST(HttpRequest.BodyPublishers.ofString(Core.json(mapper, Map.of("model", model, "input", text))));
            var embedding = send(request.build()).path("embeddings").path(0);
            if (!embedding.isArray() || embedding.isEmpty() || embedding.size() > 4096) {
                throw new IOException("Invalid embedding dimensions");
            }
            double[] values = new double[embedding.size()];
            boolean nonzero = false;
            for (int i = 0; i < values.length; i++) {
                JsonNode sample = embedding.get(i);
                if (!sample.isNumber() || !Double.isFinite(sample.doubleValue())) throw new IOException("Invalid embedding");
                values[i] = sample.doubleValue();
                nonzero |= values[i] != 0;
            }
            if (!nonzero) throw new IOException("Zero embedding");
            return values;
        } catch (IOException | IllegalArgumentException | JacksonException e) {
            throw new ApiError(503, "local embedding unavailable");
        }
    }

    Object git(String operation, JsonNode config, String project, String revision, ContextStore store) throws SQLException {
        boolean ci = operation.equals("get_ci_context");
        if (ci && !ContextResource.enabled(config, "ci_enabled")) return Map.of("enabled", false);
        if (!REVISION.matcher(revision).matches()) throw ApiError.invalid("remote lookup requires immutable commit SHA");
        String provider = config.path("git_provider").asText();
        if (provider.equals("github") && !githubToken.isEmpty()) return github(config, revision, ci);
        if (provider.equals("gitlab") && !gitlabToken.isEmpty() && !gitlab.isEmpty()) return gitlab(config, revision, ci);
        if (ci) {
            return Map.of("enabled", true, "source", "caller-supplied CI evidence", "runs", store.ciEvidence(project, revision));
        }
        return Map.of("enabled", false, "notice", "Git integration not configured");
    }

    private Object github(JsonNode config, String revision, boolean ci) {
        String repo = config.path("repository").asText();
        if (!GITHUB_REPO.matcher(repo).matches()) throw new ApiError(500, "invalid configured repository");
        String url = "https://api.github.com/repos/" + repo;
        Map<String, String> headers = Map.of("Authorization", "Bearer " + githubToken, "Accept", "application/vnd.github+json");
        if (ci) {
            var data = remote(url + "/actions/runs", headers, Map.of("head_sha", revision, "per_page", "10"));
            return Map.of("enabled", true, "runs", select(data.path("workflow_runs"), 10, "id", "status", "conclusion", "head_sha", "html_url"));
        }
        var data = remote(url + "/commits/" + revision, headers, Map.of());
        var files = new ArrayList<Map<String, JsonNode>>();
        for (JsonNode file : data.path("files")) {
            if (files.size() == 30) break;
            files.add(Map.of("path", file.path("filename"), "status", file.path("status")));
        }
        return commit(data.path("sha"), data.path("commit").path("message"), files);
    }

    private Object gitlab(JsonNode config, String revision, boolean ci) {
        String repo = config.path("repository").asText();
        if (repo.isBlank() || repo.equals(".") || repo.equals("..")) throw new ApiError(500, "invalid configured repository");
        String url = gitlab + "/projects/" + encode(repo);
        Map<String, String> headers = Map.of("PRIVATE-TOKEN", gitlabToken);
        if (ci) {
            var data = remote(url + "/pipelines", headers, Map.of("sha", revision, "per_page", "10"));
            return Map.of("enabled", true, "runs", select(data, 10, "id", "status", "sha", "web_url"));
        }
        var data = remote(url + "/repository/commits/" + revision, headers, Map.of());
        var diff = remote(url + "/repository/commits/" + revision + "/diff", headers, Map.of("per_page", "30"));
        var files = new ArrayList<JsonNode>();
        for (JsonNode file : diff) {
            if (files.size() == 30) break;
            files.add(file.path("new_path"));
        }
        return commit(data.path("id"), data.path("message"), files);
    }

    private static Map<String, Object> commit(JsonNode sha, JsonNode message, List<?> files) {
        return Map.of("enabled", true, "sha", sha, "message", Core.truncate(Core.redact(message.asText()), 500), "files", files);
    }

    private static List<Map<String, JsonNode>> select(JsonNode data, int limit, String... keys) {
        var result = new ArrayList<Map<String, JsonNode>>();
        for (JsonNode item : data) {
            if (result.size() == limit) break;
            var row = new LinkedHashMap<String, JsonNode>();
            for (String key : keys) row.put(key, item.get(key));
            result.add(row);
        }
        return result;
    }

    Object logs(JsonNode payload, JsonNode config) {
        if (payload.hasNonNull("logs")) return Core.compactLogs(ContextResource.field(payload, "logs", 100_000, true));
        if (!ContextResource.enabled(config, "loki_enabled") || loki.isEmpty()) {
            return Map.of("enabled", false, "notice", "provide sanitized logs or configure Loki");
        }
        var labels = config.path("loki_labels");
        if (!labels.isObject() || labels.isEmpty()) throw new ApiError(500, "invalid operator Loki labels");
        var terms = new ArrayList<String>();
        for (var label : labels.properties()) {
            if (!LOKI_LABEL.matcher(label.getKey()).matches() || !label.getValue().isTextual()) {
                throw new ApiError(500, "invalid operator Loki labels");
            }
            terms.add(label.getKey() + "=" + Core.json(mapper, label.getValue().textValue()));
        }
        var headers = lokiToken.isEmpty() ? Map.<String, String>of() : Map.of("Authorization", "Bearer " + lokiToken);
        Instant now = Instant.now();
        var data = remote(loki + "/loki/api/v1/query_range", headers, Map.of("query", "{" + String.join(",", terms) + "}",
                "start", nanos(now.minusSeconds(900)), "end", nanos(now), "limit", "200", "direction", "backward"));
        var lines = new ArrayList<String>();
        for (var stream : data.path("data").path("result")) {
            for (var tuple : stream.path("values")) {
                if (lines.size() == 200) break;
                lines.add(tuple.path(1).asText());
            }
            if (lines.size() == 200) break;
        }
        var response = new LinkedHashMap<>(Core.compactLogs(Core.truncate(String.join("\n", lines), 100_000)));
        response.put("enabled", true);
        response.put("window_minutes", 15);
        return response;
    }

    private JsonNode remote(String url, Map<String, String> headers, Map<String, String> params) {
        try {
            String query = params.entrySet().stream().map(e -> encode(e.getKey()) + "=" + encode(e.getValue()))
                    .collect(Collectors.joining("&"));
            return send(request(query.isEmpty() ? url : url + "?" + query, 10, headers).GET().build());
        } catch (IOException | IllegalArgumentException | JacksonException e) {
            throw new ApiError(502, "optional upstream unavailable");
        }
    }

    private static HttpRequest.Builder request(String url, int timeout, Map<String, String> headers) {
        var builder = HttpRequest.newBuilder(URI.create(url)).timeout(Duration.ofSeconds(timeout));
        headers.forEach(builder::header);
        return builder;
    }

    private JsonNode send(HttpRequest request) throws IOException {
        try {
            var response = http.send(request, info ->
                    HttpResponse.BodySubscribers.limiting(HttpResponse.BodySubscribers.ofByteArray(), RESPONSE_LIMIT));
            if (response.statusCode() / 100 != 2) throw new IOException("Upstream returned HTTP " + response.statusCode());
            var json = mapper.readTree(response.body());
            if (json == null || !(json.isArray() || json.isObject())) throw new IOException("Invalid upstream JSON");
            return json;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IOException("Upstream request interrupted", e);
        }
    }

    static String encode(String input) {
        return URLEncoder.encode(input, StandardCharsets.UTF_8).replace("+", "%20");
    }

    private static String nanos(Instant instant) {
        return Long.toString(instant.getEpochSecond() * 1_000_000_000L + instant.getNano());
    }

    private static String base(String variable) {
        return env(variable).replaceFirst("/+$", "");
    }

    private static String env(String name) {
        return System.getenv().getOrDefault(name, "");
    }
}
