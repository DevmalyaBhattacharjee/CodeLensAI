package com.codelensai.backend.services.indexing;

import com.codelensai.backend.dto.ChunkProgress;
import com.codelensai.backend.entity.CodeChunk;
import com.codelensai.backend.entity.SharedRepository;
import jakarta.persistence.EntityManager;
import java.util.ArrayList;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import lombok.RequiredArgsConstructor;
import org.hibernate.Session;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
public class ChunkStore {
    private static final int BATCH = 50;
    private final EntityManager em;
    private final JdbcTemplate jdbc;
    private final CodeChunkingService chunker;
    // Pollers can see progress without exposing uncommitted source or chunk rows.
    private final Map<UUID, ChunkProgress> progress = new ConcurrentHashMap<>();

    public ChunkProgress progress(UUID run) {
        return run == null ? null : progress.get(run);
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public void invalidate(UUID repositoryId) {
        em.createQuery("delete from CodeChunk c where c.repository.id = :id")
                .setParameter("id", repositoryId).executeUpdate();
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public int replace(SharedRepository repo, UUID run, String sha, int fileCount) {
        if (!run.equals(repo.getIndexingRun()) || !sha.equals(repo.getPendingCommitSha())) {
            throw new IllegalStateException("Stale chunking job");
        }
        var session = em.unwrap(Session.class);
        Integer previous = session.getJdbcBatchSize();
        session.setJdbcBatchSize(BATCH);
        progress.put(run, new ChunkProgress(0, fileCount, 0));
        try {
            // Flush the replacement snapshot on this transaction's connection before reading it back.
            em.flush();
            invalidate(repo.getId());
            return jdbc.query("select path, content from repository_sources where repository_id = ? order by path collate \"C\"",
                    rs -> {
                        int files = 0, count = 0;
                        var batch = new ArrayList<CodeChunk>(BATCH);
                        while (rs.next()) {
                            String path = rs.getString(1);
                            String language = CodeChunkingService.language(path);
                            for (var chunk : chunker.split(rs.getString(2))) {
                                var row = new CodeChunk(repo, run, sha, path, language, chunk.content(),
                                        chunk.index(), chunk.startLine(), chunk.endLine(), chunk.hash(), chunk.tokenCount());
                                em.persist(row);
                                batch.add(row);
                                if (batch.size() == BATCH) {
                                    em.flush();
                                    batch.forEach(em::detach);
                                    batch.clear();
                                }
                                count++;
                            }
                            progress.put(run, new ChunkProgress(++files, fileCount, count));
                        }
                        if (files != fileCount) throw new IllegalStateException("Source snapshot changed");
                        em.flush();
                        return count;
                    }, repo.getId());
        } finally {
            progress.remove(run);
            session.setJdbcBatchSize(previous);
        }
    }
}
