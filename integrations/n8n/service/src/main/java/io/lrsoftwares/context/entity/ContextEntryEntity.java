package io.lrsoftwares.context.entity;

import jakarta.persistence.Column;
import jakarta.persistence.EmbeddedId;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;
import org.hibernate.annotations.ColumnTransformer;
import org.hibernate.annotations.Formula;
import org.hibernate.annotations.Immutable;
import java.time.Instant;

/**
 * Modelo relacional de leitura. O upsert atômico é a única via de gravação.
 * O embedding de dimensão variável fica deliberadamente fora do mapeamento:
 * o repositório vetorial o manipula no PostgreSQL sem materializá-lo na JVM.
 */
@Entity
@Immutable
@Table(name = "entries", schema = "agent_context")
public class ContextEntryEntity {
    @EmbeddedId
    private ContextEntryId id;

    @Column(name = "source", nullable = false)
    private String source;

    @Column(name = "body", nullable = false)
    private String body;

    @Column(name = "metadata", columnDefinition = "jsonb", insertable = false, updatable = false)
    @ColumnTransformer(read = "cast(metadata as text)")
    private String metadata;

    @Column(name = "embedding_model", nullable = false)
    private String embeddingModel;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    // Mantém o formato textual do PostgreSQL no contrato HTTP anterior.
    @Formula("cast(updated_at as text)")
    private String updatedAtText;

    protected ContextEntryEntity() {}

    public ContextEntryId getId() { return id; }
    public String getSource() { return source; }
    public String getBody() { return body; }
    public String getMetadata() { return metadata; }
    public String getEmbeddingModel() { return embeddingModel; }
    public Instant getUpdatedAt() { return updatedAt; }
    public String getUpdatedAtText() { return updatedAtText; }
}
