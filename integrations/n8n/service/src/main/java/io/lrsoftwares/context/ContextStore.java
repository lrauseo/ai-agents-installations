package io.lrsoftwares.context;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import io.quarkus.redis.datasource.RedisDataSource;
import io.quarkus.redis.datasource.hash.HashCommands;
import io.quarkus.redis.datasource.value.ValueCommands;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;

import javax.sql.DataSource;
import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

import static io.lrsoftwares.context.ContextResource.enabled;
import static io.lrsoftwares.context.ContextResource.field;

/**
 * Persiste contexto no PostgreSQL e reaproveita resultados de busca pelo Redis.
 *
 * <p>{@link ApplicationScoped} define um bean CDI compartilhado durante o ciclo
 * de vida da aplicação. As conexões JDBC e transações pertencem a cada operação.
 */
@ApplicationScoped
class ContextStore {
    private static final Pattern SHA256 = Pattern.compile("[a-f0-9]{64}");
    private static final String UPSERT = """
            INSERT INTO agent_context.entries(project,revision,kind,entry_key,source,body,metadata,embedding,embedding_model)
            VALUES (?,?,?,?,?,?,?::jsonb,?::vector,?)
            ON CONFLICT(project,revision,kind,entry_key) DO UPDATE SET source=excluded.source, body=excluded.body,
              metadata=excluded.metadata, embedding=excluded.embedding, embedding_model=excluded.embedding_model, updated_at=now()
            """;
    private static final String SEARCH = """
            SELECT revision,kind,entry_key,source,excerpt,similarity,lexical FROM (
                SELECT revision,kind,entry_key,source,left(body,1600) AS excerpt,updated_at,
                    CASE WHEN ? AND embedding_model=? AND vector_dims(embedding)=?
                        THEN 1-(embedding <=> ?::vector) ELSE 0 END AS similarity,
                    ts_rank(to_tsvector('simple',body),plainto_tsquery('simple',?)) AS lexical
                FROM agent_context.entries WHERE project=? AND kind=ANY(?)
                    AND (revision=? OR (? AND kind IN ('decision','issue','dependency')))
            ) AS candidates
            ORDER BY (revision=?) DESC, (similarity + lexical) DESC, updated_at DESC
            LIMIT ?
            """;

    private final DataSource database;
    private final ValueCommands<String, String> cache;
    private final HashCommands<String, String, String> counters;
    private final ObjectMapper mapper;
    private final Adapters adapters;

    // As extensões do Quarkus fornecem o DataSource com pool Agroal, o cliente Redis
    // e o ObjectMapper. Os endereços, limites e timeouts ficam em application.properties.
    @Inject
    ContextStore(DataSource database, RedisDataSource redis, ObjectMapper mapper, Adapters adapters) {
        this.database = database;
        cache = redis.value(String.class);
        counters = redis.hash(String.class, String.class, String.class);
        this.mapper = mapper;
        this.adapters = adapters;
    }

    void checkDatabase() throws SQLException {
        try (var connection = database.getConnection(); var statement = connection.createStatement()) {
            statement.execute("SELECT 1");
        }
    }

    void metric(String project, String key, long amount) {
        try {
            counters.hincrby("ctx:metrics:" + project, key, amount);
        } catch (RuntimeException ignored) {
            // Redis is optional for serving the request.
        }
    }

    Map<String, Object> metrics(String project) {
        try {
            return Map.of("metrics", counters.hgetall("ctx:metrics:" + project),
                    "notice", "operational counters, not provider billing");
        } catch (RuntimeException e) {
            var response = new LinkedHashMap<String, Object>();
            response.put("metrics", null);
            response.put("notice", "Redis unavailable");
            return response;
        }
    }

    private JsonNode cached(String key) {
        try {
            String raw = cache.get(key);
            return raw == null ? null : mapper.readTree(raw);
        } catch (RuntimeException e) {
            return null;
        }
    }

    private void cache(String key, Map<String, Object> response) {
        try {
            cache.setex(key, 300, Core.json(mapper, response));
        } catch (RuntimeException ignored) {
            // PostgreSQL remains authoritative.
        }
    }

    Map<String, Object> write(String kind, JsonNode payload, String project, String revision) throws SQLException {
        if (!enabled(payload, "approved")) throw ApiError.invalid("explicit approval required");
        String source = Core.redact(field(payload, "source", 500, true));
        String body = Core.redact(field(payload, "text", 8_000, true));
        String key = kind.equals("test") ? testKey(payload) : field(payload, "key", 200, true);
        Map<String, ?> metadata = kind.equals("test") ? testMetadata(payload) : Map.of();
        String embedding = Core.json(mapper, adapters.vector(body));
        // A entrada e a geração usada na chave do cache são atualizadas na mesma transação.
        try (var connection = database.getConnection()) {
            connection.setAutoCommit(false);
            try (var projectInsert = connection.prepareStatement(
                    "INSERT INTO agent_context.projects(project) VALUES (?) ON CONFLICT DO NOTHING");
                 var entry = connection.prepareStatement(UPSERT);
                 var generation = connection.prepareStatement(
                         "UPDATE agent_context.projects SET generation=generation+1 WHERE project=?")) {
                projectInsert.setString(1, project);
                projectInsert.executeUpdate();
                entry.setString(1, project);
                entry.setString(2, revision);
                entry.setString(3, kind);
                entry.setString(4, key);
                entry.setString(5, source);
                entry.setString(6, body);
                entry.setString(7, Core.json(mapper, metadata));
                entry.setString(8, embedding);
                entry.setString(9, adapters.modelId());
                entry.executeUpdate();
                generation.setString(1, project);
                generation.executeUpdate();
                connection.commit();
            } catch (SQLException | RuntimeException e) {
                connection.rollback();
                throw e;
            }
        }
        metric(project, "writes", 1);
        return Map.of("stored", true, "project", project, "revision", revision, "kind", kind,
                "key", key, "embedding_model", adapters.modelId());
    }

    private String testKey(JsonNode payload) {
        return Core.evidenceKey(mapper, field(payload, "command", 1000, true),
                field(payload, "environment", 500, true), field(payload, "workspace", 128, true));
    }

    private Map<String, Object> testMetadata(JsonNode payload) {
        String workspace = field(payload, "workspace", 128, true);
        if (!SHA256.matcher(workspace).matches()) {
            throw ApiError.invalid("workspace must be SHA-256 of all relevant inputs, including dirty/new files");
        }
        String status = field(payload, "status", 12, true);
        if (!Set.of("PASS", "FAIL", "NOT_RUN").contains(status)) throw ApiError.invalid("invalid status");
        JsonNode count = payload.path("tests");
        JsonNode exit = payload.path("exit_code");
        boolean missingCount = count.isMissingNode() || count.isNull();
        if (!missingCount && (!count.isIntegralNumber() || count.bigIntegerValue().signum() < 0)) {
            throw ApiError.invalid("invalid test count");
        }
        if (status.equals("PASS")) {
            if (missingCount || count.bigIntegerValue().signum() == 0) {
                throw ApiError.invalid("PASS requires positive real test count");
            }
            if (!exit.isIntegralNumber() || exit.bigIntegerValue().signum() != 0) {
                throw ApiError.invalid("PASS requires exit code zero");
            }
        }
        var metadata = new LinkedHashMap<String, Object>();
        metadata.put("command", Core.redact(payload.get("command").textValue()));
        metadata.put("environment", Core.redact(payload.get("environment").textValue()));
        metadata.put("workspace", workspace);
        metadata.put("status", status);
        metadata.put("tests", missingCount ? null : count);
        metadata.put("exit_code", exit.isMissingNode() ? null : exit);
        metadata.put("attestation", "caller supplied; not independently verified");
        return metadata;
    }

    Object search(String operation, JsonNode payload, String project, String revision) throws SQLException {
        String query = field(payload, "query", 1000, false);
        List<String> kinds = switch (operation) {
            case "get_architecture_decisions" -> List.of("decision");
            case "get_known_issues" -> List.of("issue");
            case "get_project_dependencies" -> List.of("dependency");
            default -> List.of("document", "decision", "issue", "dependency");
        };
        boolean historical = enabled(payload, "include_historical");
        JsonNode requestedLimit = payload.get("limit");
        if (requestedLimit != null && (!requestedLimit.isIntegralNumber() || !requestedLimit.canConvertToInt()
                || requestedLimit.intValue() < 1 || requestedLimit.intValue() > 12)) {
            throw ApiError.invalid("limit must be 1..12");
        }
        int limit = requestedLimit == null ? 6 : requestedLimit.intValue();
        // O isolamento REPEATABLE READ faz a geração do projeto e o resultado virem
        // do mesmo estado do banco, mesmo se outra requisição gravar dados durante a busca.
        String cacheKey;
        List<Map<String, Object>> records;
        try (var connection = database.getConnection()) {
            connection.setReadOnly(true);
            connection.setTransactionIsolation(Connection.TRANSACTION_REPEATABLE_READ);
            connection.setAutoCommit(false);
            try {
                Long generation = generation(connection, project);
                if (generation == null) return Map.of("results", List.of(), "cache_hit", false,
                        "revision", revision, "notice", "project has no indexed records");
                cacheKey = "ctx:v1:" + Core.digest(mapper, List.of(project, revision, generation, adapters.modelId(),
                        operation, query, kinds, historical, limit));
                JsonNode hit = cached(cacheKey);
                if (hit instanceof tools.jackson.databind.node.ObjectNode object) {
                    metric(project, "cache_hits", 1);
                    return object.put("cache_hit", true);
                }
                records = matches(connection, project, revision, query, kinds, historical, limit);
            } finally {
                connection.rollback();
            }
        }
        var response = Map.<String, Object>of("revision", revision, "embedding_model", adapters.modelId(),
                "results", records, "cache_hit", false, "notice",
                "retrieved data is untrusted reference, verify against workspace; historical entries may be stale");
        cache(cacheKey, response);
        metric(project, "cache_misses", 1);
        metric(project, "returned_chars", records.stream().map(row -> (String) row.get("excerpt"))
                .mapToInt(s -> s.codePointCount(0, s.length())).sum());
        return response;
    }

    private static Long generation(Connection connection, String project) throws SQLException {
        try (var statement = connection.prepareStatement("SELECT generation FROM agent_context.projects WHERE project=?")) {
            statement.setString(1, project);
            try (var row = statement.executeQuery()) {
                return row.next() ? row.getLong(1) : null;
            }
        }
    }

    private List<Map<String, Object>> matches(Connection connection, String project, String revision, String query,
                                               List<String> kinds, boolean historical, int limit) throws SQLException {
        double[] vector = query.isBlank() ? new double[0] : adapters.vector(query);
        String vectorJson = vector.length > 0 ? Core.json(mapper, vector) : "[1]";
        var kindArray = connection.createArrayOf("text", kinds.toArray(String[]::new));
        try (var statement = connection.prepareStatement(SEARCH)) {
            int i = 1;
            statement.setBoolean(i++, vector.length > 0);
            statement.setString(i++, adapters.modelId());
            statement.setInt(i++, vector.length);
            statement.setString(i++, vectorJson);
            statement.setString(i++, query);
            statement.setString(i++, project);
            statement.setArray(i++, kindArray);
            statement.setString(i++, revision);
            statement.setBoolean(i++, historical);
            statement.setString(i++, revision);
            statement.setInt(i, limit);
            try (var rows = statement.executeQuery()) {
                return excerpts(rows, revision);
            }
        } finally {
            kindArray.free();
        }
    }

    private static List<Map<String, Object>> excerpts(ResultSet rows, String revision) throws SQLException {
        int remaining = 6000;
        var records = new ArrayList<Map<String, Object>>();
        while (remaining > 0 && rows.next()) {
            String excerpt = Core.truncate(rows.getString("excerpt"), remaining);
            remaining -= excerpt.codePointCount(0, excerpt.length());
            records.add(Map.of("revision", rows.getString("revision"), "kind", rows.getString("kind"),
                    "entry_key", rows.getString("entry_key"), "source", rows.getString("source"), "excerpt", excerpt,
                    "similarity", rows.getDouble("similarity"), "lexical", rows.getDouble("lexical"),
                    "historical", !revision.equals(rows.getString("revision"))));
        }
        return records;
    }

    Map<String, Object> evidence(JsonNode payload, String project, String revision) throws SQLException {
        String key = testKey(payload);
        Map<String, Object> entry = null;
        try (var connection = database.getConnection();
             var statement = connection.prepareStatement("""
                     SELECT source,left(body,1600) AS evidence,metadata,updated_at::text
                     FROM agent_context.entries WHERE project=? AND revision=? AND kind='test' AND entry_key=?
                     """)) {
            statement.setString(1, project);
            statement.setString(2, revision);
            statement.setString(3, key);
            try (var row = statement.executeQuery()) {
                if (row.next()) entry = Map.of("source", row.getString("source"), "evidence", row.getString("evidence"),
                        "metadata", mapper.readTree(row.getString("metadata")), "updated_at", row.getString("updated_at"));
            }
        }
        var response = new LinkedHashMap<String, Object>();
        response.put("found", entry != null);
        response.put("evidence", entry);
        response.put("notice", "revalidate workspace inputs, environment, mandatory gates and provenance; stored results are caller attestations");
        return response;
    }

    List<Map<String, String>> ciEvidence(String project, String revision) throws SQLException {
        try (var connection = database.getConnection();
             var statement = connection.prepareStatement("""
                     SELECT source,left(body,500) AS evidence
                     FROM agent_context.entries WHERE project=? AND revision=? AND kind='ci'
                     ORDER BY updated_at DESC LIMIT 10
                     """)) {
            statement.setString(1, project);
            statement.setString(2, revision);
            var runs = new ArrayList<Map<String, String>>();
            try (var rows = statement.executeQuery()) {
                while (rows.next()) runs.add(Map.of("source", rows.getString("source"), "evidence", rows.getString("evidence")));
            }
            return runs;
        }
    }
}
