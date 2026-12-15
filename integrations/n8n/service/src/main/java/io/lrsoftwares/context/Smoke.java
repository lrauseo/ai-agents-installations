package io.lrsoftwares.context;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

/**
 * Exercita o contrato HTTP da API com dados sintéticos do projeto demo.
 *
 * <p>O Quarkus já precisa estar em execução. Este main chama a API por HTTP,
 * passando pelos mesmos endpoints usados pelos workflows do n8n.
 */
public final class Smoke {
    private final ObjectMapper json = new tools.jackson.databind.json.JsonMapper();
    private final HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5))
            .followRedirects(HttpClient.Redirect.NEVER).build();
    private final String base = System.getenv().getOrDefault("CONTEXT_API_URL", "http://context-api:8080").replaceFirst("/+$", "");
    private final String revision = "smoke-" + UUID.randomUUID().toString().replace("-", "");
    private final String read = Provision.required("CONTEXT_READ_TOKEN");
    private final String write = Provision.required("CONTEXT_WRITE_TOKEN");

    public static void main(String[] args) throws Exception {
        if (args.length != 0) throw new IllegalArgumentException("Smoke uses only the dedicated demo project");
        new Smoke().run();
    }

    private void run() throws Exception {
        var query = Map.<String, Object>of("query", "Keycloak");
        check(call("get_project_context", query, read, 200).path("results").isEmpty(), "Expected empty demo revision");
        call("ingest_document", Map.of(), read, 401);
        call("get_context_metrics", Map.of(), write, 401);

        var document = new LinkedHashMap<String, Object>(Map.of("source", "fixture", "key", "auth",
                "text", "Keycloak gateway OAuth2 test fixture", "approved", false));
        call("ingest_document", document, write, 400);
        document.put("approved", true);
        check(call("ingest_document", document, write, 200).path("stored").asBoolean(), "Ingest failed");
        var first = call("get_project_context", query, read, 200);
        check(first.path("results").path(0).path("excerpt").asText().contains("Keycloak"), "Search did not find fixture");
        check(call("get_project_context", query, read, 200).path("cache_hit").asBoolean(), "Redis cache did not hit");

        document.put("text", "Keycloak updated fixture token=syntheticBodySecret email=synthetic@example.invalid");
        call("ingest_document", document, write, 200);
        var updated = call("get_project_context", query, read, 200);
        check(!updated.path("cache_hit").asBoolean()
                && updated.path("results").path(0).path("excerpt").asText().contains("updated"), "Cache invalidation failed");
        check(!updated.toString().contains("syntheticBodySecret")
                && !updated.toString().contains("synthetic@example.invalid"), "Sensitive search result");
        var cached = call("get_project_context", query, read, 200);
        check(cached.path("cache_hit").asBoolean() && !cached.toString().contains("syntheticBodySecret"),
                "Sensitive cache result");
        var rejected = new LinkedHashMap<String, Object>(document);
        rejected.put("text", "-----BEGIN PRIVATE KEY-----\nsyntheticPrivateKey");
        call("ingest_document", rejected, write, 400);

        var logs = call("analyze_service_logs", Map.of("logs", "ERROR token=demoSecret\nERROR token=demoSecret"), read, 200);
        check(logs.path("groups").path(0).path("count").asInt() == 2 && !logs.toString().contains("demoSecret"), "Log redaction/grouping failed");

        var evidence = new LinkedHashMap<String, Object>(Map.of("source", "fixture", "text", "synthetic test result",
                "command", "mvn test --token 'syntheticCommandSecret'", "environment", "jdk27 api_key=syntheticEnvironmentSecret", "workspace", "a".repeat(64),
                "status", "PASS", "tests", 1, "exit_code", 0, "approved", true));
        check(call("save_test_evidence", evidence, write, 200).path("stored").asBoolean(), "Evidence write failed");
        check(call("get_test_evidence", evidence, read, 200).path("found").asBoolean(), "Evidence lookup failed");
        var saved = call("get_test_evidence", evidence, read, 200).path("evidence");
        check(saved.path("metadata").path("status").asText().equals("PASS")
                && saved.path("updated_at").isTextual(), "JPA evidence projection contract failed");
        call("save_ci_evidence", Map.of("source", "fixture-ci", "key", "ci-1",
                "text", "synthetic CI result", "approved", true), write, 200);
        evidence.put("workspace", "b".repeat(64));
        check(!call("get_test_evidence", evidence, read, 200).path("found").asBoolean(), "Fingerprint isolation failed");
        verifyStoredRedaction();
        System.out.println("Smoke passed; synthetic fixtures remain in demo revision " + revision);
    }

    private JsonNode call(String operation, Map<String, Object> data, String token, int expectedStatus) throws Exception {
        var payload = new LinkedHashMap<>(data);
        payload.put("project", "demo");
        payload.put("revision", revision);
        var request = HttpRequest.newBuilder(URI.create(base + "/v1/" + operation)).timeout(Duration.ofSeconds(45))
                .header("Authorization", "Bearer " + token).header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(Core.json(json, payload))).build();
        var response = http.send(request, ignored ->
                HttpResponse.BodySubscribers.limiting(HttpResponse.BodySubscribers.ofByteArray(), 2_000_000));
        check(response.statusCode() == expectedStatus, operation + " returned HTTP " + response.statusCode() + ", expected " + expectedStatus);
        return json.readTree(response.body());
    }

    /** Confere o dado persistido, não apenas a resposta HTTP já filtrada. */
    private void verifyStoredRedaction() throws java.sql.SQLException {
        String url = System.getenv().getOrDefault("DB_JDBC_URL",
                "jdbc:postgresql://context-postgres:5432/agent_context");
        String user = System.getenv().getOrDefault("CONTEXT_DB_USER", "context");
        try (var connection = java.sql.DriverManager.getConnection(url, user, Provision.required("CONTEXT_DB_PASSWORD"));
             var statement = connection.prepareStatement(
                     "SELECT source, body, metadata::text FROM agent_context.entries WHERE project=? AND revision=?")) {
            statement.setString(1, "demo");
            statement.setString(2, revision);
            try (var rows = statement.executeQuery()) {
                int count = 0;
                while (rows.next()) {
                    count++;
                    for (int column = 1; column <= 3; column++) {
                        String stored = rows.getString(column);
                        for (String secret : new String[]{"syntheticBodySecret", "synthetic@example.invalid",
                                "syntheticCommandSecret", "syntheticEnvironmentSecret", "syntheticPrivateKey"}) {
                            check(!stored.contains(secret), "Sensitive value reached PostgreSQL");
                        }
                    }
                }
                check(count >= 3, "Expected persisted smoke fixtures");
            }
        }
    }

    private static void check(boolean success, String message) {
        if (!success) throw new IllegalStateException(message);
    }
}
