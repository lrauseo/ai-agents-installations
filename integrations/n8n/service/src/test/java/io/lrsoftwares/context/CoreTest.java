package io.lrsoftwares.context;

import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

class CoreTest {
    @Test
    void preservesExistingUnicodeEvidenceKey() {
        assertEquals("f88424d0b1f44ea81950677f367fc0a2d8e8eee15ffcc1fdc4c8b35a1ec7454f",
                Core.evidenceKey(new JsonMapper(), "mvn test -Dtipo=ação\n", "jdk 27 🎯", "a".repeat(64)));
    }

    @Test
    void preservesExistingLexicalVector() {
        double[] expected = new double[384];
        for (int index : new int[]{28, 196, 205, 355}) expected[index] = 1 / Math.sqrt(5);
        expected[210] = -1 / Math.sqrt(5);
        assertArrayEquals(expected, Core.hashedVector("Straße MAẞE ΙΣ ① café"), 1e-12);
        assertEquals(1, Core.hashedVector("")[0]);
    }

    @Test
    void normalizesAndRedactsLogsBeforeGrouping() {
        var result = Core.compactLogs("""
                INFO ready
                2026-12-11T10:01:30Z ERROR token=first request=0123456789abcdef
                2026-12-11T10:01:31Z ERROR token=second request=0123456789aaaaaa
                """);
        assertEquals(3, result.get("lines"));
        assertEquals(2, result.get("matching_lines"));
        assertEquals(List.of(Map.of("sample", "<time> ERROR token=[REDACTED] request=<id>", "count", 2)),
                result.get("groups"));
        assertEquals("[EMAIL] [ID] [JWT]", Core.redact("a@example.com 123.456.789-09 eyJx.y.z"));
    }

    @Test
    void truncatesWithoutSplittingUnicodeCodePoints() {
        assertEquals("A🎯", Core.truncate("A🎯Z", 2));
    }
}
