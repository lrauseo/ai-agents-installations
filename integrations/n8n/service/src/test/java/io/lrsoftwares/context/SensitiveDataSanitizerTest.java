package io.lrsoftwares.context;

import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;
import java.util.Map;
import static org.junit.jupiter.api.Assertions.*;

class SensitiveDataSanitizerTest {
    private final JsonMapper json = new JsonMapper();
    private final SensitiveDataSanitizer sanitizer = new SensitiveDataSanitizer(json);

    @Test
    void masksNestedObjectsArraysAndJsonStringsWithoutMutatingInput() {
        var input = json.valueToTree(Map.of("text", """
                {"customer":{"nome":"Synthetic Person","cpf":12345678909},
                 "items":[{"client_secret":"syntheticSecret","email":"synthetic@example.invalid"}],
                 "purpose":"Keycloak gateway integration"}
                """, "metadata", Map.of("accessToken", Map.of("value", "syntheticNestedSecret"))));
        var result = sanitizer.sanitize(input);
        String serialized = json.writeValueAsString(result.payload());
        for (String secret : new String[]{"Synthetic Person", "12345678909", "syntheticSecret",
                "synthetic@example.invalid", "syntheticNestedSecret"}) assertFalse(serialized.contains(secret), secret);
        assertTrue(serialized.contains("Keycloak gateway integration"));
        assertTrue(json.writeValueAsString(input).contains("syntheticSecret"));
        assertFalse(json.writeValueAsString(result.audit()).contains("syntheticSecret"));
    }

    @Test
    void masksQuotedJsonAssignmentsShellCredentialsHeadersAndUrlUserInfo() {
        String input = """
                payload={"password":"synthetic secret with spaces","client_secret":"escaped \\"quote\\" secret"}
                curl --token 'synthetic cli secret' --password=syntheticPassword
                Authorization: Bearer syntheticBearer
                Cookie: session=syntheticSession; other=syntheticOther
                jdbc:postgresql://syntheticUser:syntheticUrlPassword@localhost/db
                https://example.invalid/api?api_key=syntheticQuerySecret&limit=1
                """;
        String safe = SensitiveDataSanitizer.redact(input);
        assertFalse(SensitiveDataSanitizer.redact("Authorization=Bearer syntheticEqualsSecret")
                .contains("syntheticEqualsSecret"));
        for (String value : new String[]{"synthetic secret", "escaped", "synthetic cli", "syntheticPassword",
                "syntheticBearer", "syntheticSession", "syntheticOther", "syntheticUser", "syntheticUrlPassword",
                "syntheticQuerySecret"}) assertFalse(safe.contains(value), safe);
    }

    @Test
    void masksBrazilianDocumentsPhonesAndKnownTokenFormats() {
        String safe = SensitiveDataSanitizer.redact(
                "123.456.789-09 12345678909 12.345.678/0001-90 12345678000190 +55 (41) 99999-1234 "
                + "synthetic@example.invalid eyJabc.abcdef.ghijkl ghp_" + "x".repeat(30));
        assertEquals("[ID] [ID] [CNPJ] [CNPJ] [PHONE] [EMAIL] [JWT] [REDACTED]", safe);
    }

    @Test
    void rejectsPrivateKeysAndRecognizedDatabaseDumpsWithGenericErrors() {
        assertThrows(ApiError.class, () -> sanitizer.sanitize(json.valueToTree(
                Map.of("-----BEGIN PRIVATE KEY-----", "synthetic"))));
        for (String input : new String[]{"-----BEGIN RSA PRIVATE KEY-----\nsyntheticKey",
                "-- PostgreSQL database dump\nCOPY users FROM stdin;",
                "-- MySQL dump 10.0\nsyntheticDump", "PGDMP syntheticDump"}) {
            var error = assertThrows(ApiError.class, () -> sanitizer.sanitize(json.valueToTree(Map.of("text", input))));
            assertEquals(400, error.status);
            assertFalse(error.getMessage().contains("synthetic"));
            assertNull(error.getCause());
        }
    }

    @Test
    void rejectsSensitiveIdentifiersAndFieldCollisionsButPreservesTechnicalKeys() {
        assertThrows(ApiError.class, () -> sanitizer.identifier("synthetic@example.invalid"));
        assertEquals("a".repeat(64), sanitizer.identifier("a".repeat(64)));
        assertEquals("feature/auth-v2", sanitizer.identifier("feature/auth-v2"));
        assertThrows(ApiError.class, () -> sanitizer.sanitize(json.valueToTree(
                Map.of("one@example.invalid", 1, "two@example.invalid", 2))));
    }

    @Test
    void rejectsExcessiveNestingAndPreservesOrdinaryTechnicalContent() {
        var nested = json.createObjectNode();
        var current = nested;
        for (int i = 0; i < 34; i++) current = current.putObject("child");
        assertThrows(ApiError.class, () -> sanitizer.sanitize(nested));
        String text = "Java 27, PostgreSQL 16, HTTP 401, /api/v1, revision " + "a".repeat(64);
        assertEquals(text, SensitiveDataSanitizer.redact(text));
    }
}
