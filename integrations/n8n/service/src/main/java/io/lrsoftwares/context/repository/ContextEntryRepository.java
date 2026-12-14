package io.lrsoftwares.context.repository;

import io.lrsoftwares.context.entity.ContextEntryEntity;
import io.lrsoftwares.context.entity.ContextEntryId;
import io.lrsoftwares.context.dto.EvidenceProjection;
import io.lrsoftwares.context.dto.CiEvidenceProjection;
import io.quarkus.hibernate.orm.panache.PanacheRepositoryBase;
import jakarta.enterprise.context.ApplicationScoped;
import java.util.List;
import java.util.Optional;

@ApplicationScoped
public class ContextEntryRepository implements PanacheRepositoryBase<ContextEntryEntity, ContextEntryId> {
    // CAST evita conflito entre a sintaxe PostgreSQL :: e parâmetros nomeados do Hibernate.
    private static final String UPSERT = """
            INSERT INTO agent_context.entries(project,revision,kind,entry_key,source,body,metadata,embedding,embedding_model)
            VALUES (?1,?2,?3,?4,?5,?6,CAST(?7 AS jsonb),CAST(?8 AS vector),?9)
            ON CONFLICT(project,revision,kind,entry_key) DO UPDATE SET source=excluded.source, body=excluded.body,
              metadata=excluded.metadata, embedding=excluded.embedding, embedding_model=excluded.embedding_model, updated_at=now()
            """;

    /** Upsert nativo preserva a atomicidade e aceita embeddings de diferentes dimensões. */
    public void upsert(ContextEntryId id, String source, String body, String metadata, String embedding, String model) {
        getEntityManager().createNativeQuery(UPSERT)
                .setParameter(1, id.getProject()).setParameter(2, id.getRevision())
                .setParameter(3, id.getKind()).setParameter(4, id.getEntryKey())
                .setParameter(5, source).setParameter(6, body).setParameter(7, metadata)
                .setParameter(8, embedding).setParameter(9, model).executeUpdate();
    }

    public Optional<EvidenceProjection> evidence(ContextEntryId id) {
        return getEntityManager().createQuery("""
                select new io.lrsoftwares.context.dto.EvidenceProjection(
                    e.source, substring(e.body, 1, 1600), e.metadata, e.updatedAtText)
                from ContextEntryEntity e where e.id = :id
                """, EvidenceProjection.class).setParameter("id", id).getResultList().stream().findFirst();
    }

    public List<CiEvidenceProjection> ciEvidence(String project, String revision) {
        return getEntityManager().createQuery("""
                select new io.lrsoftwares.context.dto.CiEvidenceProjection(e.source, substring(e.body, 1, 500))
                from ContextEntryEntity e where e.id.project = :project
                    and e.id.revision = :revision and e.id.kind = 'ci'
                order by e.updatedAt desc
                """, CiEvidenceProjection.class).setParameter("project", project)
                .setParameter("revision", revision).setMaxResults(10).getResultList();
    }
}
