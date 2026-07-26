-- ============================================================
-- V7: Hybrid search support (Stage 2, Task 10).
--
-- Two independent search backends are provisioned on tpr_item_version:
--
--   1) Vector similarity (pgvector). OPTIONAL -- the `vector` extension is
--      not present in every PostgreSQL distribution and creating it needs
--      privileges the target cluster may not grant. The whole block is
--      therefore guarded: if the extension cannot be created, the migration
--      still succeeds and the application transparently degrades to
--      full-text search only (see SemanticSearchService / VectorSupport).
--
--   2) Full-text search (built-in tsvector + GIN). ALWAYS provisioned.
--      `content_fts` is a STORED generated column, so adding it rewrites the
--      table once and back-fills every existing row -- no application-side
--      backfill job is needed and the value can never drift from `content`.
--
-- Flyway runs as the schema-owner superuser (`tpr`), which bypasses RLS.
-- Column-level grants are inherited from the existing table grants issued
-- in V5, so `tpr_app` needs no additional privileges here.
-- ============================================================

-- ------------------------------------------------------------
-- 1) pgvector extension (best effort).
-- ------------------------------------------------------------
DO $$
BEGIN
    CREATE EXTENSION IF NOT EXISTS vector;
EXCEPTION WHEN OTHERS THEN
    RAISE NOTICE 'pgvector extension unavailable (%). Semantic search will '
                 'fall back to full-text search only.', SQLERRM;
END $$;

-- ------------------------------------------------------------
-- 2) Embedding column + IVFFlat index (only when pgvector is present).
--
--    1536 dimensions matches the configured embedding model
--    (search.embedding.dimensions). Cosine distance (`<=>`) is used by
--    SemanticSearchService, hence vector_cosine_ops.
-- ------------------------------------------------------------
DO $$
BEGIN
    IF EXISTS (SELECT 1 FROM pg_extension WHERE extname = 'vector') THEN
        ALTER TABLE tpr_item_version
            ADD COLUMN IF NOT EXISTS embedding vector(1536);

        CREATE INDEX IF NOT EXISTS idx_version_embedding
            ON tpr_item_version
            USING ivfflat (embedding vector_cosine_ops)
            WITH (lists = 100);
    END IF;
END $$;

-- ------------------------------------------------------------
-- 3) Full-text search column + GIN index (unconditional).
--
--    The 'german' text-search configuration is the primary content
--    language of the platform; it degrades gracefully for English content
--    because both the indexed document and the query are normalised with
--    the same configuration.
-- ------------------------------------------------------------
ALTER TABLE tpr_item_version
    ADD COLUMN IF NOT EXISTS content_fts tsvector
        GENERATED ALWAYS AS (to_tsvector('german', coalesce(content, ''))) STORED;

CREATE INDEX IF NOT EXISTS idx_version_fts
    ON tpr_item_version USING gin (content_fts);
