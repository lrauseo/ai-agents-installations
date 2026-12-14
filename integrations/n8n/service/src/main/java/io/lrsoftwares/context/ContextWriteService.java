package io.lrsoftwares.context;

import io.lrsoftwares.context.entity.ContextEntryId;
import io.lrsoftwares.context.repository.ContextEntryRepository;
import io.lrsoftwares.context.repository.ProjectRepository;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;
import jakarta.transaction.Transactional;

/** Fronteira JTA: cadastro, upsert e geração de cache são confirmados juntos. */
@ApplicationScoped
class ContextWriteService {
    private final ProjectRepository projects;
    private final ContextEntryRepository entries;

    @Inject
    ContextWriteService(ProjectRepository projects, ContextEntryRepository entries) {
        this.projects = projects;
        this.entries = entries;
    }

    @Transactional
    void save(ContextEntryId id, String source, String body, String metadata, String embedding, String model) {
        projects.ensureExists(id.getProject());
        entries.upsert(id, source, body, metadata, embedding, model);
        projects.incrementGeneration(id.getProject());
    }
}
