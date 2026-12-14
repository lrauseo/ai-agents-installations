package io.lrsoftwares.context;

import io.lrsoftwares.context.entity.ContextEntryId;
import io.lrsoftwares.context.repository.ContextEntryRepository;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;
import jakarta.transaction.Transactional;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;
import static io.lrsoftwares.context.PayloadFields.field;

/** Validação da evidência e leitura por projeção JPA. */
@ApplicationScoped
class TestEvidenceService {
    private static final Pattern SHA256 = Pattern.compile("[a-f0-9]{64}");
    private final ContextEntryRepository repository;
    private final ObjectMapper mapper;

    @Inject
    TestEvidenceService(ContextEntryRepository repository, ObjectMapper mapper) {
        this.repository = repository;
        this.mapper = mapper;
    }

    String testKey(JsonNode payload) {
        return Core.evidenceKey(mapper, field(payload, "command", 1000, true),
                field(payload, "environment", 500, true), field(payload, "workspace", 128, true));
    }

    Map<String, Object> testMetadata(JsonNode payload) {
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


    @Transactional
    Map<String, Object> evidence(JsonNode payload, String project, String revision) {
        var projection = repository.evidence(new ContextEntryId(project, revision, "test", testKey(payload)));
        var response = new LinkedHashMap<String, Object>();
        response.put("found", projection.isPresent());
        response.put("evidence", projection.map(row -> Map.<String, Object>of(
                "source", row.source(), "evidence", row.evidence(), "metadata", mapper.readTree(row.metadata()),
                "updated_at", row.updatedAt())).orElse(null));
        response.put("notice", "revalidate workspace inputs, environment, mandatory gates and provenance; stored results are caller attestations");
        return response;
    }
}
