-- Kept in its own schema so the database can be shared with another application.
-- pgvector must be installed in the database (CREATE EXTENSION vector, done by an admin or the other app);
-- this creates it if this user may.
CREATE EXTENSION IF NOT EXISTS vector WITH SCHEMA public;

-- One row per source document (a corpus file or an upload)
CREATE TABLE documents (
    id            BIGSERIAL PRIMARY KEY,
    source        TEXT        NOT NULL UNIQUE,          -- e.g. k8s:concepts/workloads/pods/pod-lifecycle.md
    title         TEXT        NOT NULL,
    url           TEXT,
    content_hash  CHAR(64)    NOT NULL,                 -- SHA-256 of the cleaned text: unchanged documents are skipped
    chunk_count   INT         NOT NULL DEFAULT 0,
    ingested_at   TIMESTAMPTZ NOT NULL DEFAULT now()
);

CREATE TABLE chunks (
    id             BIGSERIAL PRIMARY KEY,
    document_id    BIGINT      NOT NULL REFERENCES documents (id) ON DELETE CASCADE,
    ordinal        INT         NOT NULL,
    heading_path   TEXT        NOT NULL,                -- "Pod Lifecycle > Container probes > Types of probe"
    content        TEXT        NOT NULL,
    embed_hash     CHAR(64)    NOT NULL,                -- SHA-256 of the exact text embedded: lets unchanged chunks reuse vectors
    embedding      public.vector(1536) NOT NULL,
    -- Keyword search: headings weigh more than body text
    tsv            TSVECTOR GENERATED ALWAYS AS (
                       setweight(to_tsvector('english', heading_path), 'A') ||
                       setweight(to_tsvector('english', content), 'B')) STORED,
    UNIQUE (document_id, ordinal)
);
CREATE INDEX idx_chunks_embedding ON chunks USING hnsw (embedding public.vector_cosine_ops);
CREATE INDEX idx_chunks_tsv ON chunks USING gin (tsv);
CREATE INDEX idx_chunks_embed_hash ON chunks (embed_hash);

CREATE TABLE ingestion_runs (
    id               BIGSERIAL PRIMARY KEY,
    started_at       TIMESTAMPTZ NOT NULL DEFAULT now(),
    finished_at      TIMESTAMPTZ,
    status           VARCHAR(16) NOT NULL,              -- RUNNING, SUCCEEDED, FAILED
    trigger          VARCHAR(16) NOT NULL,              -- STARTUP, ADMIN, UPLOAD
    docs_seen        INT NOT NULL DEFAULT 0,
    docs_added       INT NOT NULL DEFAULT 0,
    docs_updated     INT NOT NULL DEFAULT 0,
    docs_unchanged   INT NOT NULL DEFAULT 0,
    docs_deleted     INT NOT NULL DEFAULT 0,
    chunks_embedded  INT NOT NULL DEFAULT 0,
    chunks_reused    INT NOT NULL DEFAULT 0,
    embedding_tokens BIGINT NOT NULL DEFAULT 0,
    cost_usd         NUMERIC(14, 8) NOT NULL DEFAULT 0,
    error            TEXT
);

-- Public questions, for the daily budget and for debugging answers
CREATE TABLE questions (
    id             BIGSERIAL PRIMARY KEY,
    created_at     TIMESTAMPTZ NOT NULL DEFAULT now(),
    question       TEXT        NOT NULL,
    mode           VARCHAR(16) NOT NULL,
    abstained      BOOLEAN     NOT NULL,
    answer         TEXT        NOT NULL,
    citations      JSONB       NOT NULL,
    retrieved      JSONB       NOT NULL,
    cost_usd       NUMERIC(14, 8) NOT NULL,
    latency_ms     INT         NOT NULL,
    client_hash    CHAR(16)                            -- truncated hash of the client IP, never the IP itself
);
CREATE INDEX idx_questions_created ON questions (created_at);

CREATE TABLE eval_runs (
    id                BIGSERIAL PRIMARY KEY,
    created_at        TIMESTAMPTZ NOT NULL DEFAULT now(),
    finished_at       TIMESTAMPTZ,
    status            VARCHAR(16) NOT NULL,             -- RUNNING, SUCCEEDED, FAILED
    mode              VARCHAR(16) NOT NULL,             -- KEYWORD, VECTOR, HYBRID, HYBRID_RERANK
    answers           BOOLEAN     NOT NULL,             -- answers generated (not only retrieval)
    judge             BOOLEAN     NOT NULL,             -- LLM faithfulness judge used
    question_set      VARCHAR(32) NOT NULL,             -- version of the labelled set
    config            JSONB       NOT NULL,             -- models, k, chunking: what the numbers depend on
    metrics           JSONB,
    cost_usd          NUMERIC(14, 8) NOT NULL DEFAULT 0,
    error             TEXT
);

CREATE TABLE eval_results (
    run_id            BIGINT  NOT NULL REFERENCES eval_runs (id) ON DELETE CASCADE,
    question_id       VARCHAR(16) NOT NULL,
    answerable        BOOLEAN NOT NULL,
    retrieved         JSONB   NOT NULL,                 -- [{source, chunkId, rank}]
    first_gold_rank   INT,                              -- rank (1-based) of the first chunk from a gold document
    answer            TEXT,
    abstained         BOOLEAN,
    check_passed      BOOLEAN,
    check_detail      TEXT,
    cited             JSONB,
    citation_precision DOUBLE PRECISION,
    faithfulness      DOUBLE PRECISION,
    judge_notes       TEXT,
    cost_usd          NUMERIC(14, 8) NOT NULL DEFAULT 0,
    latency_ms        INT     NOT NULL,
    PRIMARY KEY (run_id, question_id)
);
