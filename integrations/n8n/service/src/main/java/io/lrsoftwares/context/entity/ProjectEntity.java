package io.lrsoftwares.context.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

/** Projeto e geração monotônica usada para invalidar o cache Redis. */
@Entity
@Table(name = "projects", schema = "agent_context")
public class ProjectEntity {
    @Id
    @Column(name = "project")
    private String project;

    @Column(name = "generation", nullable = false)
    private long generation;

    protected ProjectEntity() {}

    public String getProject() { return project; }
    public long getGeneration() { return generation; }
}
