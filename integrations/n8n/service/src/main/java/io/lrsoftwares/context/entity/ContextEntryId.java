package io.lrsoftwares.context.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Embeddable;
import java.io.Serializable;
import java.util.Objects;

/** Identidade composta existente, sem migração destrutiva. */
@Embeddable
public class ContextEntryId implements Serializable {
    @Column(name = "project")
    private String project;
    @Column(name = "revision")
    private String revision;
    @Column(name = "kind")
    private String kind;
    @Column(name = "entry_key")
    private String entryKey;

    protected ContextEntryId() {}

    public ContextEntryId(String project, String revision, String kind, String entryKey) {
        this.project = project;
        this.revision = revision;
        this.kind = kind;
        this.entryKey = entryKey;
    }

    public String getProject() { return project; }
    public String getRevision() { return revision; }
    public String getKind() { return kind; }
    public String getEntryKey() { return entryKey; }

    @Override
    public boolean equals(Object other) {
        if (this == other) return true;
        if (!(other instanceof ContextEntryId id)) return false;
        return Objects.equals(project, id.project) && Objects.equals(revision, id.revision)
                && Objects.equals(kind, id.kind) && Objects.equals(entryKey, id.entryKey);
    }

    @Override
    public int hashCode() { return Objects.hash(project, revision, kind, entryKey); }
}
