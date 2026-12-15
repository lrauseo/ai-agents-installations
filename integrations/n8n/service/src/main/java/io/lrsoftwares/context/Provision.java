package io.lrsoftwares.context;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.node.ObjectNode;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * Utilitário executado pela linha de comando para validar ou importar workflows do n8n.
 *
 * <p>O método main é executado em um processo Java separado, sem iniciar o servidor
 * Quarkus. O modo dry-run valida os arquivos locais antes de qualquer chamada externa.
 */
public final class Provision {
    private static final ObjectMapper JSON = new tools.jackson.databind.json.JsonMapper();
    private static final String PROJECT = "AI Agents - Context Platform";
    private static final String WORKFLOW_PREFIX = "REPLACE_WORKFLOW_";
    private final HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5))
            .followRedirects(HttpClient.Redirect.NEVER).build();
    private final URI base;
    private final String apiKey;

    private Provision() {
        base = URI.create(required("N8N_URL").replaceFirst("/+$", ""));
        if (!"https".equalsIgnoreCase(base.getScheme()) || base.getHost() == null || base.getUserInfo() != null
                || base.getQuery() != null || base.getFragment() != null) {
            throw new IllegalArgumentException("N8N_URL must be the trusted HTTPS instance URL");
        }
        apiKey = SecretFiles.required("N8N_API_KEY");
    }

    public static void main(String[] args) throws Exception {
        var flags = Set.of(args);
        if (!Set.of("--dry-run", "--project-only", "--include-write").containsAll(flags)) {
            throw new IllegalArgumentException("Supported flags: --dry-run, --project-only, --include-write");
        }
        var workflows = load();
        verify(workflows);
        if (!flags.contains("--dry-run")) new Provision().run(workflows, flags);
    }

    private static Map<String, ObjectNode> load() throws IOException {
        var workflows = new LinkedHashMap<String, ObjectNode>();
        try (var paths = Files.list(Path.of("workflows"))) {
            for (Path file : paths.filter(p -> p.toString().endsWith(".json")).sorted().toList()) {
                String name = file.getFileName().toString();
                workflows.put(name.substring(0, name.length() - 5), (ObjectNode) JSON.readTree(file.toFile()));
            }
        }
        if (workflows.isEmpty()) throw new IllegalArgumentException("No workflow JSON found");
        return workflows;
    }

    private static void verify(Map<String, ObjectNode> workflows) {
        var names = new HashSet<String>();
        for (var entry : workflows.entrySet()) {
            var workflow = entry.getValue();
            String name = workflow.path("name").asText();
            if (name.isBlank() || !names.add(name) || !workflow.path("active").isBoolean()
                    || workflow.path("active").booleanValue()) {
                throw new IllegalArgumentException("Require uniquely named inactive workflow: " + entry.getKey());
            }
            var nodes = new HashSet<String>();
            for (JsonNode node : workflow.path("nodes")) {
                if (!nodes.add(node.required("name").asText())) throw new IllegalArgumentException(name + " has duplicate nodes");
                String target = node.path("parameters").path("workflowId").path("value").asText();
                if (target.startsWith(WORKFLOW_PREFIX) && !workflows.containsKey(target.substring(WORKFLOW_PREFIX.length()))) {
                    throw new IllegalArgumentException(name + " has undefined workflow " + target);
                }
            }
            if (nodes.isEmpty() || !workflow.path("connections").isObject() || !workflow.path("settings").isObject()) {
                throw new IllegalArgumentException("Missing workflow structure: " + name);
            }
            for (var connection : workflow.path("connections").properties()) {
                if (!nodes.contains(connection.getKey())) throw new IllegalArgumentException(name + " has undefined source");
                for (var outputs : connection.getValue()) {
                    for (var edges : outputs) {
                        for (var edge : edges) {
                            if (!nodes.contains(edge.path("node").asText())) throw new IllegalArgumentException(name + " has undefined target");
                        }
                    }
                }
            }
        }
        System.out.printf("Validated %d inactive JSON graphs (not n8n runtime).%n", workflows.size());
    }

    private void run(Map<String, ObjectNode> workflows, Set<String> flags) throws IOException, InterruptedException {
        if (flags.contains("--project-only")) {
            project();
            return;
        }
        boolean write = flags.contains("--include-write");
        var requiredCredentials = new ArrayList<>(List.of("READ_API", "MCP_READ"));
        if (write) requiredCredentials.addAll(List.of("WRITE_API", "MCP_WRITE"));
        var keys = new LinkedHashMap<String, String>();
        for (String name : requiredCredentials) {
            keys.put("REPLACE_" + name + "_CREDENTIAL", required("N8N_" + name + "_CREDENTIAL_ID"));
        }
        String project = project();
        var wanted = workflows.entrySet().stream().filter(e -> write || !isWriter(e.getKey()))
                .sorted(Map.Entry.comparingByKey(java.util.Comparator.<String, Boolean>comparing(k -> k.startsWith("mcp-"))
                        .thenComparing(java.util.Comparator.naturalOrder()))).toList();
        var existing = list("/workflows", "&projectId=" + Adapters.encode(project)).stream()
                .map(w -> w.path("name").asText()).collect(java.util.stream.Collectors.toSet());
        var collisions = wanted.stream().map(e -> e.getValue().path("name").asText()).filter(existing::contains).toList();
        if (!collisions.isEmpty()) throw new IllegalStateException("Existing workflows found; no overwrites: " + collisions);
        var ids = new LinkedHashMap<String, String>();
        for (var entry : wanted) {
            var payload = resolve(entry.getValue(), project, keys, ids);
            var response = request("/workflows", payload);
            String id = id(response);
            ids.put(entry.getKey(), id);
            System.out.printf("Created inactive %s %s%n", entry.getKey(), id);
        }
        System.out.println(JSON.writerWithDefaultPrettyPrinter().writeValueAsString(Map.of("project_id", project, "workflow_ids", ids)));
        System.out.println("Validate credentials, links and settings in n8n; publish manually after smoke tests.");
    }

    private static boolean isWriter(String name) {
        return name.startsWith("save_") || name.equals("ingest_document") || name.equals("mcp-write");
    }

    private static ObjectNode resolve(ObjectNode workflow, String project, Map<String, String> keys, Map<String, String> ids) {
        var payload = workflow.deepCopy().retain("name", "nodes", "connections", "settings");
        payload.put("projectId", project);
        for (var node : payload.path("nodes")) {
            for (var credential : node.path("credentials")) {
                String placeholder = credential.path("id").asText();
                String key = keys.get(placeholder);
                if (key == null) throw new IllegalArgumentException("Missing credential ID for " + placeholder);
                ((ObjectNode) credential).put("id", key);
            }
            var target = node.path("parameters").path("workflowId");
            String placeholder = target.path("value").asText();
            if (placeholder.startsWith(WORKFLOW_PREFIX)) {
                String id = ids.get(placeholder.substring(WORKFLOW_PREFIX.length()));
                if (id == null) throw new IllegalStateException("Subworkflow is not provisioned: " + placeholder);
                ((ObjectNode) target).put("value", id);
            }
        }
        return payload;
    }

    private String project() throws IOException, InterruptedException {
        String explicit = System.getenv("N8N_PROJECT_ID");
        if (explicit != null && !explicit.isBlank()) {
            return id(request("/projects/" + Adapters.encode(explicit), null));
        }
        var matches = list("/projects", "").stream().filter(p -> PROJECT.equals(p.path("name").asText())).toList();
        if (matches.size() > 1) throw new IllegalStateException("Ambiguous project name; set N8N_PROJECT_ID");
        String project = id(matches.isEmpty() ? request("/projects", Map.of("name", PROJECT)) : matches.getFirst());
        System.out.printf("%s project %s%n", matches.isEmpty() ? "Created" : "Using", project);
        return project;
    }

    private List<JsonNode> list(String path, String filters) throws IOException, InterruptedException {
        var items = new ArrayList<JsonNode>();
        var seen = new HashSet<String>();
        String cursor = "";
        do {
            var response = request(path + "?limit=100" + filters + (cursor.isEmpty() ? "" : "&cursor=" + Adapters.encode(cursor)), null);
            var data = response.get("data");
            if (data == null || !data.isArray()) throw new IllegalStateException("Invalid n8n listing response");
            data.forEach(items::add);
            cursor = response.path("nextCursor").asText("");
            if (!cursor.isEmpty() && !seen.add(cursor)) throw new IllegalStateException("Repeated pagination cursor");
        } while (!cursor.isEmpty());
        return items;
    }

    private JsonNode request(String path, Object payload) throws IOException, InterruptedException {
        var builder = HttpRequest.newBuilder(URI.create(base + "/api/v1" + path)).timeout(Duration.ofSeconds(40))
                .header("X-N8N-API-KEY", apiKey).header("Accept", "application/json");
        if (payload != null) {
            builder.header("Content-Type", "application/json").header("Idempotency-Key", UUID.randomUUID().toString())
                    .POST(HttpRequest.BodyPublishers.ofString(Core.json(JSON, payload)));
        }
        var response = http.send(builder.build(), ignored ->
                HttpResponse.BodySubscribers.limiting(HttpResponse.BodySubscribers.ofByteArray(), 10_000_000));
        if (response.statusCode() / 100 != 2) {
            throw new IllegalStateException((payload == null ? "GET " : "POST ") + path.split("\\?", 2)[0]
                    + " failed HTTP " + response.statusCode() + "; inspect instance/version/permissions before retrying.");
        }
        return JSON.readTree(response.body());
    }

    private static String id(JsonNode response) {
        String value = response.path("id").asText();
        if (value.isBlank()) throw new IllegalStateException("Missing ID in n8n response");
        return value;
    }

    static String required(String name) {
        String value = System.getenv(name);
        if (value == null || value.isBlank()) throw new IllegalArgumentException("Set " + name);
        return value;
    }
}
