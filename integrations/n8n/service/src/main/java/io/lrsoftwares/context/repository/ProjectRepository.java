package io.lrsoftwares.context.repository;

import io.lrsoftwares.context.entity.ProjectEntity;
import io.quarkus.hibernate.orm.panache.PanacheRepositoryBase;
import jakarta.enterprise.context.ApplicationScoped;

/** Panache fornece consultas e atualizações sem boilerplate de JDBC. */
@ApplicationScoped
public class ProjectRepository implements PanacheRepositoryBase<ProjectEntity, String> {
    /** Registro idempotente, inclusive com requisições concorrentes. */
    public void ensureExists(String project) {
        getEntityManager().createNativeQuery(
                "INSERT INTO agent_context.projects(project) VALUES (?1) ON CONFLICT DO NOTHING")
                .setParameter(1, project).executeUpdate();
    }

    /** Incremento atômico: evita read-modify-write e perda de atualizações. */
    public void incrementGeneration(String project) {
        if (update("generation = generation + 1 where project = ?1", project) != 1) {
            throw new IllegalStateException("Project generation update failed");
        }
    }
}
