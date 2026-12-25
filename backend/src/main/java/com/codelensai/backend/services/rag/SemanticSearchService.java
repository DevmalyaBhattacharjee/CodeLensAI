package com.codelensai.backend.services.rag;

import com.codelensai.backend.exceptions.NotFoundException;
import com.codelensai.backend.repository.RepositoryImportRepository;
import com.codelensai.backend.services.RepositoryImportService;
import com.codelensai.backend.services.github.DiscoveryService;
import com.codelensai.backend.services.indexing.EmbeddingService;
import com.codelensai.backend.services.indexing.SourceEmbeddingModel;
import java.time.Instant;
import java.util.Arrays;
import java.util.List;
import java.util.UUID;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;

@Service
public class SemanticSearchService {
    record Snapshot(UUID id, UUID user, UUID link, long githubId, String sha, String model, Instant published) {}
    record Hit(String path, int firstLine, int lastLine, String text) {}

    private final RepositoryImportRepository links;
    private final RepositoryImportService imports;
    private final DiscoveryService discovery;
    private final SourceEmbeddingModel embeddings;
    private final JdbcTemplate jdbc;
    private final int topK;
    private final double threshold;

    public SemanticSearchService(RepositoryImportRepository links, RepositoryImportService imports,
            DiscoveryService discovery, SourceEmbeddingModel embeddings, JdbcTemplate jdbc,
            @Value("${app.rag.top-k}") int topK, @Value("${app.rag.threshold}") double threshold) {
        if (topK < 1 || topK > 50 || !Double.isFinite(threshold) || threshold < -1 || threshold > 1)
            throw new IllegalArgumentException("Invalid RAG retrieval settings");
        this.links = links;
        this.imports = imports;
        this.discovery = discovery;
        this.embeddings = embeddings;
        this.jdbc = jdbc;
        this.topK = topK;
        this.threshold = threshold;
    }

    Snapshot snapshot(UUID user, UUID id) {
        var link = links.findByUserIdAndRepositoryId(user, id).filter(l -> !l.isUnavailable())
                .orElseThrow(() -> new NotFoundException("Public import not found."));
        var r = link.getRepository();
        if (!"public".equals(r.getVisibility())) throw new NotFoundException("Public import not found.");
        // A failed replacement can leave a valid previously published index.
        if (r.getIndexedAt() == null || r.getIndexedCommitSha() == null || r.getEmbeddingModel() == null
                || !r.getIndexedCommitSha().equals(r.getSourceCommitSha()))
            throw new ResponseStatusException(HttpStatus.CONFLICT, "This repository has no published index.");
        return new Snapshot(id, user, link.getId(), r.getGithubRepoId(), r.getIndexedCommitSha(),
                r.getEmbeddingModel(), r.getIndexedAt());
    }

    String verify(Snapshot index) {
        if (!index.equals(snapshot(index.user(), index.id()))) throw changed();
        String name;
        try {
            name = discovery.publicById(index.user(), index.githubId()).fullName();
        } catch (NotFoundException denied) {
            imports.revoke(index.id(), index.link());
            throw denied;
        }
        if (!index.equals(snapshot(index.user(), index.id()))) throw changed();
        return name;
    }

    List<Hit> search(Snapshot index, String question) {
        if (embeddings.configurationError() != null)
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, embeddings.configurationError());
        verify(index);
        var profile = embeddings.inspect();
        if (!index.model().equals(profile.identity())) throw changed();
        verify(index);
        var vector = embeddings.embedQuestion(question, profile);
        EmbeddingService.validateVectors(List.<float[]>of(vector), 1);
        if (!profile.equals(embeddings.inspect())) throw changed();
        verify(index);
        // Rank only linked chunks within this user's published snapshot; never apply a global LIMIT first.
        return jdbc.query("""
                with matches as (
                  select distinct on (c.content_hash) c.file_path, c.start_line, c.end_line, c.content,
                         1 - (v.embedding <=> cast(? as vector)) as score
                  from repository_imports i
                  join shared_repositories r on r.id=i.repository_id
                  join chunk_embeddings e on e.repository_id=r.id and e.commit_sha=r.indexed_commit_sha
                       and e.model=r.embedding_model
                  join code_chunks c on c.id=e.chunk_id and c.repository_id=r.id
                       and c.commit_sha=e.commit_sha and c.content_hash=e.content_hash
                  join embedding_vectors v on v.repository_id=r.id and v.content_hash=e.content_hash and v.model=e.model
                  where i.id=? and i.user_id=? and not i.unavailable and r.id=? and r.visibility='public'
                    and r.indexed_commit_sha=? and r.embedding_model=? and r.indexed_at=?
                  order by c.content_hash, c.file_path, c.chunk_index
                )
                select file_path, start_line, end_line, content from matches
                where score >= ? order by score desc, file_path, start_line limit ?
                """, (rs, n) -> new Hit(rs.getString(1), rs.getInt(2), rs.getInt(3), rs.getString(4)),
                Arrays.toString(vector), index.link(), index.user(), index.id(), index.sha(), index.model(),
                java.sql.Timestamp.from(index.published()), threshold, topK);
    }

    private static ResponseStatusException changed() {
        return new ResponseStatusException(HttpStatus.CONFLICT, "Index or embedding model changed. Check configuration or re-index.");
    }
}
