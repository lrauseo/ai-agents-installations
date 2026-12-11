
CREATE EXTENSION IF NOT EXISTS vector;
CREATE SCHEMA IF NOT EXISTS agent_context;
CREATE TABLE IF NOT EXISTS agent_context.projects (
  project text PRIMARY KEY, generation bigint NOT NULL DEFAULT 0
);
CREATE TABLE IF NOT EXISTS agent_context.entries (
  project text NOT NULL REFERENCES agent_context.projects(project),
  revision text NOT NULL, kind text NOT NULL CHECK (kind IN ('document','decision','issue','dependency','test','ci')),
  entry_key text NOT NULL, source text NOT NULL, body text NOT NULL,
  metadata jsonb NOT NULL DEFAULT '{}', embedding vector NOT NULL, embedding_model text NOT NULL,
  updated_at timestamptz NOT NULL DEFAULT now(),
  PRIMARY KEY(project, revision, kind, entry_key)
);
CREATE INDEX IF NOT EXISTS context_lookup ON agent_context.entries(project,revision,kind);
CREATE INDEX IF NOT EXISTS context_text ON agent_context.entries USING gin (to_tsvector('simple',body));
-- Exact vector ranking first; add model-specific HNSW after measuring corpus size.
