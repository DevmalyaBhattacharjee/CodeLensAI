package com.codelensai.backend.services.indexing;

import jakarta.annotation.PostConstruct;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.List;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.context.annotation.DependsOn;
import org.springframework.core.io.ClassPathResource;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.init.ResourceDatabasePopulator;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

@Repository
@DependsOn("entityManagerFactory")
@RequiredArgsConstructor
public class EmbeddingStore {
    private final JdbcTemplate jdbc;

    @PostConstruct
    void initialize() {
        new ResourceDatabasePopulator(new ClassPathResource("embeddings.sql")).execute(jdbc.getDataSource());
    }

    // One approximate-neighbor graph for each exact model revision and preprocessing scheme.
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void ensureIndex(String model) {
        if (!model.matches("[A-Za-z0-9._:-]{1,200}")) throw new EmbeddingFailure("Invalid embedding model identity.");
        String name = "ix_embedding_" + UUID.nameUUIDFromBytes(model.getBytes(StandardCharsets.UTF_8))
                .toString().replace("-", "");
        if (jdbc.queryForObject("select to_regclass(?) is not null", Boolean.class, name)) return;
        jdbc.queryForObject("select 1 from pg_advisory_xact_lock(81721, 7)", Integer.class);
        jdbc.execute("create index if not exists " + name + " on embedding_vectors using hnsw "
                + "(embedding vector_cosine_ops) where model = '" + model + "'");
    }

    record Input(String path, String text, int tokens, String hash, boolean cached) {}

    List<Input> inputs(UUID repo, UUID run, String sha, String model) {
        return jdbc.query("""
                select c.file_path, c.content, c.token_count, c.content_hash, v.content_hash is not null
                from code_chunks c left join embedding_vectors v
                  on v.repository_id=c.repository_id and v.content_hash=c.content_hash and v.model=?
                where c.repository_id=? and c.indexing_run=? and c.commit_sha=?
                order by c.file_path, c.chunk_index
                """, (rs, i) -> new Input(rs.getString(1), rs.getString(2), rs.getInt(3),
                rs.getString(4), rs.getBoolean(5)), model, repo, run, sha);
    }

    void save(UUID repo, String model, List<Input> batch, List<float[]> vectors) {
        jdbc.batchUpdate("""
                insert into embedding_vectors(repository_id, model, content_hash, embedding)
                values (?, ?, ?, cast(? as vector)) on conflict do nothing
                """, new org.springframework.jdbc.core.BatchPreparedStatementSetter() {
            public int getBatchSize() { return batch.size(); }
            public void setValues(java.sql.PreparedStatement ps, int i) throws java.sql.SQLException {
                ps.setObject(1, repo);
                ps.setString(2, model);
                ps.setString(3, batch.get(i).hash());
                ps.setString(4, Arrays.toString(vectors.get(i)));
            }
        });
    }

    void publish(UUID repo, UUID run, String sha, String model, int count) {
        int linked = jdbc.update("""
                insert into chunk_embeddings(chunk_id, repository_id, commit_sha, model, content_hash)
                select id, repository_id, commit_sha, ?, content_hash from code_chunks
                where repository_id=? and indexing_run=? and commit_sha=?
                """, model, repo, run, sha);
        if (linked != count || count == 0) throw new EmbeddingFailure("Incomplete embedding publication.");
        jdbc.update("""
                delete from embedding_vectors v where repository_id=? and not exists (
                  select 1 from chunk_embeddings c where c.repository_id=v.repository_id
                    and c.model=v.model and c.content_hash=v.content_hash)
                """, repo);
    }

    public void invalidate(UUID id) {
        jdbc.update("delete from embedding_vectors where repository_id=?", id);
    }
}
