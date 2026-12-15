package io.lrsoftwares.context;

import io.lrsoftwares.context.cache.ContextMetrics;
import io.lrsoftwares.context.entity.ContextEntryId;
import io.quarkus.redis.datasource.RedisDataSource;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;
import java.lang.reflect.Proxy;
import java.util.Map;
import static org.junit.jupiter.api.Assertions.*;

class ContextSanitizationTest {
    private final JsonMapper json = new JsonMapper();
    private final RecordingWriter writer = new RecordingWriter();
    private final RecordingAdapters adapters = new RecordingAdapters();
    private final TestEvidenceService evidence = new TestEvidenceService(null, json);
    // Redis indisponível é tolerado pelo bean real de métricas.
    private final RedisDataSource redis = (RedisDataSource) Proxy.newProxyInstance(
            RedisDataSource.class.getClassLoader(), new Class<?>[]{RedisDataSource.class},
            (proxy, method, args) -> null);
    private final ContextService service = new ContextService(null, writer, null, evidence, null,
            new ContextMetrics(redis), json, adapters, new SensitiveDataSanitizer(json));

    @Test
    void sendsOnlySanitizedTextToEmbeddingAndPersistsSafeBodySourceMetadata() {
        var payload = json.valueToTree(Map.of("approved", true, "source", "synthetic@example.invalid",
                "text", "{\"password\":\"syntheticBodySecret\",\"topic\":\"Keycloak\"}",
                "command", "mvn test --token 'synthetic command secret'", "environment", "api_key=syntheticEnvSecret",
                "workspace", "a".repeat(64), "status", "PASS", "tests", 1, "exit_code", 0));
        String expectedKey = evidence.testKey(payload);
        service.write("test", payload, "demo", "revision");
        assertEquals(1, adapters.calls);
        assertFalse(adapters.input.contains("syntheticBodySecret"));
        assertTrue(adapters.input.contains("Keycloak"));
        assertEquals(1, writer.calls);
        assertEquals(expectedKey, writer.id.getEntryKey());
        assertEquals("[EMAIL]", writer.source);
        assertEquals(adapters.input, writer.body);
        assertFalse(writer.metadata.contains("synthetic command secret"));
        assertFalse(writer.metadata.contains("syntheticEnvSecret"));
        assertTrue(writer.metadata.contains("sanitization"));
        assertEquals("[1.0]", writer.embedding);
    }

    @Test
    void blocksProhibitedPayloadBeforeEmbeddingOrWrite() {
        var payload = json.valueToTree(Map.of("approved", true, "source", "fixture", "key", "key",
                "text", "-----BEGIN PRIVATE KEY-----\nsynthetic"));
        assertThrows(ApiError.class, () -> service.write("document", payload, "demo", "revision"));
        assertEquals(0, adapters.calls);
        assertEquals(0, writer.calls);
    }

    @Test
    void blocksSensitiveKeysBeforeEmbeddingOrWrite() {
        var payload = json.valueToTree(Map.of("approved", true, "source", "fixture",
                "key", "synthetic@example.invalid", "text", "Keycloak"));
        assertThrows(ApiError.class, () -> service.write("document", payload, "demo", "revision"));
        assertEquals(0, adapters.calls);
        assertEquals(0, writer.calls);
    }

    private static class RecordingWriter extends ContextWriteService {
        int calls;
        ContextEntryId id;
        String source, body, metadata, embedding;
        RecordingWriter() { super(null, null); }
        @Override void save(ContextEntryId id, String source, String body, String metadata, String embedding, String model) {
            calls++;
            this.id = id;
            this.source = source;
            this.body = body;
            this.metadata = metadata;
            this.embedding = embedding;
        }
    }

    private class RecordingAdapters extends Adapters {
        int calls;
        String input;
        RecordingAdapters() { super(json); }
        @Override double[] vector(String text) { calls++; input = text; return new double[]{1}; }
        @Override String modelId() { return "synthetic-model"; }
    }
}
