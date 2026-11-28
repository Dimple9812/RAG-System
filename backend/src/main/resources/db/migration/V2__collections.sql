-- Documents are grouped into collections; every question is answered from one collection only.
CREATE TABLE collections (
    id           VARCHAR(48) PRIMARY KEY,               -- url-safe slug, e.g. "kubernetes", "company-handbook"
    name         TEXT        NOT NULL,
    description  TEXT,
    builtin      BOOLEAN     NOT NULL DEFAULT false,    -- the bundled Kubernetes docs: indexed from disk, has the evaluation set
    created_at   TIMESTAMPTZ NOT NULL DEFAULT now()
);
INSERT INTO collections (id, name, description, builtin)
VALUES ('kubernetes', 'Kubernetes documentation',
        'Concepts, Pod configuration tasks and basics tutorials from kubernetes.io (CC BY 4.0).', true);

ALTER TABLE documents ADD COLUMN collection_id VARCHAR(48) NOT NULL DEFAULT 'kubernetes'
    REFERENCES collections (id) ON DELETE CASCADE;
ALTER TABLE documents ALTER COLUMN collection_id DROP DEFAULT;
ALTER TABLE documents ADD COLUMN file_type VARCHAR(16);
ALTER TABLE documents ADD COLUMN size_bytes BIGINT;
CREATE INDEX idx_documents_collection ON documents (collection_id);

-- Uploads made before collections existed belong to the Kubernetes collection; give them collection-scoped sources.
UPDATE documents SET source = 'upload:kubernetes/' || substring(source FROM 8) WHERE source LIKE 'upload:%' AND source NOT LIKE 'upload:%/%';

ALTER TABLE questions ADD COLUMN collection_id VARCHAR(48);
ALTER TABLE eval_runs ADD COLUMN collection_id VARCHAR(48) NOT NULL DEFAULT 'kubernetes';
