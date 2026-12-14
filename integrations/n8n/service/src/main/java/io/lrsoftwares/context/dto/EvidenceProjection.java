package io.lrsoftwares.context.dto;

/** Projeções evitam carregar texto integral e embeddings nas consultas de evidência. */
public record EvidenceProjection(String source, String evidence, String metadata, String updatedAt) {}
