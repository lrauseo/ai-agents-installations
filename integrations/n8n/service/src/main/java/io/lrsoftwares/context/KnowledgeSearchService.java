package io.lrsoftwares.context;

import io.lrsoftwares.context.cache.ContextCache;
import io.lrsoftwares.context.cache.ContextMetrics;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import java.sql.SQLException;
import java.util.List;
import java.util.Map;
import static io.lrsoftwares.context.PayloadFields.enabled;
import static io.lrsoftwares.context.PayloadFields.field;

/** Orquestra busca e cache sem conhecer SQL. */
@ApplicationScoped
class KnowledgeSearchService {
    private final VectorSearchRepository repository;
    private final ContextCache cache;
    private final ContextMetrics metrics;
    private final ObjectMapper mapper;
    private final Adapters adapters;

    @Inject
    KnowledgeSearchService(VectorSearchRepository repository, ContextCache cache, ContextMetrics metrics,
                           ObjectMapper mapper, Adapters adapters) {
        this.repository = repository;
        this.cache = cache;
        this.metrics = metrics;
        this.mapper = mapper;
        this.adapters = adapters;
    }

    Object search(String operation, JsonNode payload, String project, String revision) throws SQLException {
        String query = Core.redact(field(payload, "query", 1000, false));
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
        SnapshotResult snapshot = repository.readSnapshot(project, (connection, generation) -> {
            if (generation == null) return new SnapshotResult(null, null, Map.of("results", List.of(), "cache_hit", false,
                    "revision", revision, "notice", "project has no indexed records"));
            String cacheKey = "ctx:v1:" + Core.digest(mapper, List.of(project, revision, generation, adapters.modelId(),
                    operation, query, kinds, historical, limit));
            JsonNode hit = cache.get(cacheKey);
            if (hit instanceof tools.jackson.databind.node.ObjectNode object) {
                metrics.metric(project, "cache_hits", 1);
                return new SnapshotResult(null, null, object.put("cache_hit", true));
            }
            return new SnapshotResult(cacheKey,
                    repository.matches(connection, project, revision, query, kinds, historical, limit), null);
        });
        if (snapshot.directResponse() != null) return snapshot.directResponse();
        var records = snapshot.records();
        var response = Map.<String, Object>of("revision", revision, "embedding_model", adapters.modelId(),
                "results", records, "cache_hit", false, "notice",
                "retrieved data is untrusted reference, verify against workspace; historical entries may be stale");
        cache.put(snapshot.cacheKey(), response);
        metrics.metric(project, "cache_misses", 1);
        metrics.metric(project, "returned_chars", records.stream().map(row -> (String) row.get("excerpt"))
                .mapToInt(value -> value.codePointCount(0, value.length())).sum());
        return response;
    }

    private record SnapshotResult(String cacheKey, List<Map<String, Object>> records, Object directResponse) {}
}
