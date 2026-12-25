package com.codelensai.backend.services.indexing;

import com.codelensai.backend.dto.IndexStatusResponse;
import com.codelensai.backend.entity.SharedRepository;
import com.codelensai.backend.exceptions.NotFoundException;
import com.codelensai.backend.repository.RepositoryImportRepository;
import com.codelensai.backend.repository.SharedRepositoryRepository;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Map;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

@Service
@RequiredArgsConstructor
@Transactional
public class IndexJobs {
    public record Job(UUID run, UUID userId, UUID linkId, long githubId, IndexStatusResponse status) {
        UUID id() { return status.repositoryId(); }
    }

    private final ChunkStore chunks;
    private final EmbeddingService embeddings;
    private final SharedRepositoryRepository shared;
    private final RepositoryImportRepository imports;

    public Job reserve(UUID id, UUID userId) {
        var repo = shared.lockById(id).orElseThrow(IndexJobs::unavailable);
        var link = imports.findByUserIdAndRepositoryId(userId, id).orElseThrow(IndexJobs::unavailable);
        if (link.isUnavailable()) throw unavailable();
        if (repo.getIndexingRun() != null) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "This repository is already being processed.");
        }
        UUID run = UUID.randomUUID();
        repo.queue(run);
        return new Job(run, userId, link.getId(), repo.getGithubRepoId(),
                new IndexStatusResponse(id, repo.getIndexStatus(), 0, 0, repo.getChunkCount(),
                        repo.getIndexedAt(), null, repo.getSourceCommitSha(), repo.getSourceFetchedAt(), repo.getSourceFileCount(), null,
                        embeddings.status(run, repo.getEmbeddingModel())));
    }

    private SharedRepository active(Job job) {
        var repo = shared.lockById(job.id()).orElseThrow(IndexJobs::unavailable);
        if (!job.run().equals(repo.getIndexingRun())) throw unavailable();
        imports.findByUserIdAndRepositoryId(job.userId(), job.id())
                .filter(link -> !link.isUnavailable() && link.getId().equals(job.linkId()))
                .orElseThrow(IndexJobs::unavailable);
        return repo;
    }

    private static NotFoundException unavailable() {
        return new NotFoundException("Public repository is unavailable.");
    }

    public void progress(Job job, String sha, int total, int processed) {
        active(job).progress(sha, total, processed);
    }

    public void finish(Job job, String sha, Map<String, String> sources) {
        // Hold the shared row lock until both the snapshot and its chunks commit.
        var repo = active(job);
        repo.replaceSources(sources);
        int count = chunks.replace(repo, job.run(), sha, sources.size());
        if (!imports.existsById(job.linkId())) throw unavailable();
        var model = embeddings.generate(job, sha, count, repo.getIndexedAt() != null);
        if (!imports.existsById(job.linkId())) throw unavailable();
        repo.prepared(count, model);
    }

    public void fail(Job job, String message) {
        shared.lockById(job.id()).filter(r -> job.run().equals(r.getIndexingRun()))
                .ifPresent(r -> r.fail(message));
    }

    // A process restart or lost worker must not leave a permanent reservation.
    @Scheduled(fixedDelay = 60000)
    public void expireStalled() {
        var cutoff = Instant.now().minus(30, ChronoUnit.MINUTES);
        for (var repo : shared.findByIndexingRunIsNotNullAndProgressAtBefore(cutoff)) {
            repo.fail("Source preparation timed out. Retry indexing.");
        }
    }
}
