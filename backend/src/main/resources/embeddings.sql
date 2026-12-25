-- Applied after Hibernate creates code_chunks. Existing data is left in place.
CREATE UNIQUE INDEX IF NOT EXISTS uq_chunk_vector_source
    ON code_chunks(id, repository_id, commit_sha, content_hash);

CREATE TABLE IF NOT EXISTS embedding_vectors (
    repository_id uuid NOT NULL REFERENCES shared_repositories(id) ON DELETE CASCADE,
    model varchar(200) NOT NULL,
    content_hash varchar(64) NOT NULL CHECK (content_hash ~ '^[0-9a-f]{64}$'),
    embedding vector(768) NOT NULL CHECK (vector_norm(embedding) > 0),
    created_at timestamptz NOT NULL DEFAULT now(),
    PRIMARY KEY (repository_id, model, content_hash)
);

CREATE TABLE IF NOT EXISTS chunk_embeddings (
    chunk_id uuid PRIMARY KEY,
    repository_id uuid NOT NULL,
    commit_sha varchar(64) NOT NULL,
    model varchar(200) NOT NULL,
    content_hash varchar(64) NOT NULL,
    FOREIGN KEY (chunk_id, repository_id, commit_sha, content_hash)
        REFERENCES code_chunks(id, repository_id, commit_sha, content_hash) ON DELETE CASCADE,
    FOREIGN KEY (repository_id, model, content_hash)
        REFERENCES embedding_vectors(repository_id, model, content_hash) ON DELETE CASCADE
);
CREATE INDEX IF NOT EXISTS ix_chunk_embeddings_lookup
    ON chunk_embeddings(repository_id, model, content_hash);
