package io.lrsoftwares.context;

import io.lrsoftwares.context.cache.ContextMetrics;
import io.lrsoftwares.context.entity.ContextEntryId;
import io.lrsoftwares.context.repository.ContextEntryRepository;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;
import jakarta.transaction.Transactional;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import javax.sql.DataSource;
import java.sql.SQLException;
import java.util.List;
import java.util.Map;
import static io.lrsoftwares.context.PayloadFields.enabled;
import static io.lrsoftwares.context.PayloadFields.field;

/** Fachada de casos de uso, sem SQL de negócio e sem dependência do recurso REST. */
@ApplicationScoped
class ContextService {
    private final DataSource database;
    private final ContextWriteService writer;
    private final KnowledgeSearchService searchService;
    private final TestEvidenceService evidenceService;
    private final ContextEntryRepository entries;
    private final ContextMetrics metrics;
    private final ObjectMapper mapper;
    private final Adapters adapters;
    private final SensitiveDataSanitizer sanitizer;

    @Inject
    ContextService(DataSource database, ContextWriteService writer, KnowledgeSearchService searchService,
                   TestEvidenceService evidenceService, ContextEntryRepository entries,
                   ContextMetrics metrics, ObjectMapper mapper, Adapters adapters, SensitiveDataSanitizer sanitizer) {
        this.database = database;
        this.writer = writer;
        this.searchService = searchService;
        this.evidenceService = evidenceService;
        this.entries = entries;
        this.metrics = metrics;
        this.mapper = mapper;
        this.adapters = adapters;
        this.sanitizer = sanitizer;
    }

    void checkDatabase() throws SQLException {
        try (var connection = database.getConnection(); var statement = connection.createStatement()) {
            statement.execute("SELECT 1");
        }
    }

    void metric(String project, String key, long amount) { metrics.metric(project, key, amount); }
    Map<String, Object> metrics(String project) { return metrics.metrics(project); }

    Map<String, Object> write(String kind, JsonNode payload, String project, String revision) {
        if (!enabled(payload, "approved")) throw ApiError.invalid("explicit approval required");
        // Valida limites e evidências originais antes de transformar o conteúdo.
        field(payload, "source", 500, true);
        field(payload, "text", 8_000, true);
        String key = kind.equals("test") ? evidenceService.testKey(payload)
                : SensitiveDataSanitizer.identifier(field(payload, "key", 200, true));
        SensitiveDataSanitizer.identifier(project);
        SensitiveDataSanitizer.identifier(revision);
        if (kind.equals("test")) evidenceService.testMetadata(payload);
        var sanitized = sanitizer.sanitize(payload);
        JsonNode safe = sanitized.payload();
        String source = safe.path("source").asText();
        String body = safe.path("text").asText();
        var metadata = new java.util.LinkedHashMap<String, Object>();
        if (kind.equals("test")) metadata.putAll(evidenceService.testMetadata(safe));
        metadata.put("sanitization", sanitized.audit());
        String embedding = Core.json(mapper, adapters.vector(body));
        // Embedding e validação ocorrem antes da abertura da transação JTA.
        writer.save(new ContextEntryId(project, revision, kind, key), source, body,
                Core.json(mapper, metadata), embedding, adapters.modelId());
        metrics.metric(project, "writes", 1);
        return Map.of("stored", true, "project", project, "revision", revision, "kind", kind,
                "key", key, "embedding_model", adapters.modelId(), "sanitization", sanitized.audit());
    }


    Object search(String operation, JsonNode payload, String project, String revision) throws SQLException {
        return searchService.search(operation, payload, project, revision);
    }

    Map<String, Object> evidence(JsonNode payload, String project, String revision) {
        return evidenceService.evidence(payload, project, revision);
    }

    @Transactional
    List<Map<String, String>> ciEvidence(String project, String revision) {
        return entries.ciEvidence(project, revision).stream()
                .map(row -> Map.of("source", row.source(), "evidence", row.evidence())).toList();
    }
}
