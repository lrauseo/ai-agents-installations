package io.lrsoftwares.context;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

class SecretFilesTest {
    @TempDir Path directory;

    @Test
    void readsLongTokenAndRemovesEditorLineEnding() throws Exception {
        Path file = directory.resolve("token");
        String token = "synthetic-" + "a".repeat(600);
        Files.writeString(file, token + "\r\n");
        assertEquals(token, SecretFiles.required("N8N_API_KEY",
                Map.of("N8N_API_KEY_FILE", file.toString())));
    }

    @Test
    void preservesDirectEnvironmentSupport() {
        assertEquals("synthetic", SecretFiles.required("N8N_API_KEY",
                Map.of("N8N_API_KEY", "synthetic")));
    }

    @Test
    void rejectsAmbiguousConfiguration() {
        assertThrows(IllegalArgumentException.class, () -> SecretFiles.required("N8N_API_KEY",
                Map.of("N8N_API_KEY", "synthetic", "N8N_API_KEY_FILE", "unused")));
    }

    @Test
    void rejectsMissingEmptyUnreadableAndMultilineWithoutLeakingSecret() throws Exception {
        assertThrows(IllegalArgumentException.class, () -> SecretFiles.required("N8N_API_KEY", Map.of()));
        Path file = directory.resolve("token");
        Map<String, String> env = Map.of("N8N_API_KEY_FILE", file.toString());
        assertThrows(IllegalArgumentException.class, () -> SecretFiles.required("N8N_API_KEY", env));
        Files.writeString(file, " \n");
        assertThrows(IllegalArgumentException.class, () -> SecretFiles.required("N8N_API_KEY", env));
        Files.writeString(file, "synthetic-secret\nsecond-line");
        var error = assertThrows(IllegalArgumentException.class,
                () -> SecretFiles.required("N8N_API_KEY", env));
        assertFalse(error.getMessage().contains("synthetic-secret"));
        assertNull(error.getCause());
    }
}
