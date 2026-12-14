package io.lrsoftwares.context.dto;

import java.util.Map;

public record SearchMatch(String revision, String kind, String entryKey, String source,
                          String excerpt, double similarity, double lexical, boolean historical) {
    /** Mantém os nomes de campos já consumidos pelo n8n. */
    public Map<String, Object> toResponse() {
        return Map.of("revision", revision, "kind", kind, "entry_key", entryKey, "source", source,
                "excerpt", excerpt, "similarity", similarity, "lexical", lexical, "historical", historical);
    }
}
