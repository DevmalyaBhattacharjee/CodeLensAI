package com.codelensai.backend.services;

import com.codelensai.backend.dto.RepositoryResponse;
import com.codelensai.backend.dto.DiscoveryResponse.PublicRepo;
import com.codelensai.backend.entity.RepositoryImport;
import com.codelensai.backend.entity.SharedRepository;
import com.codelensai.backend.entity.User;
import com.codelensai.backend.exceptions.BadRequestException;
import com.codelensai.backend.exceptions.NotFoundException;
import com.codelensai.backend.repository.RepositoryImportRepository;
import com.codelensai.backend.repository.SharedRepositoryRepository;
import com.codelensai.backend.services.github.DiscoveryService;
import com.codelensai.backend.services.github.GithubUrlParser;
import com.codelensai.backend.services.indexing.ChunkStore;
import com.codelensai.backend.services.indexing.EmbeddingService;
import com.codelensai.backend.services.indexing.EmbeddingStore;
import jakarta.persistence.EntityManager;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

@Service
@RequiredArgsConstructor
public class RepositoryImportService {
    private final ChunkStore chunks;
    private final EmbeddingService embeddings;
    private final EmbeddingStore vectors;
    private final DiscoveryService discovery;
    private final SharedRepositoryRepository shared;
    private final RepositoryImportRepository imports;
    private final EntityManager entities;
    private final TransactionTemplate transactions;

    public record Result(boolean created, RepositoryResponse repository) {}

    public Result importPublic(UUID userId, String owner, String name) {
        var target = GithubUrlParser.parse(owner + "/" + name);
        if (!target.owner().equals(owner) || !name.equals(target.repository())) {
            throw new BadRequestException("Use an owner and a repository name.");
        }
        // Validate visibility and fetch authoritative metadata before taking any database locks.
        var source = discovery.publicByName(userId, target.owner(), target.repository());
        return transactions.execute(tx -> {
            shared.lockGithubId(source.githubRepoId());
            var repo = shared.findByGithubRepoId(source.githubRepoId()).map(existing -> {
                existing.refresh(source);
                return existing;
            }).orElseGet(() -> shared.save(new SharedRepository(source)));
            var existing = imports.findByUserIdAndRepositoryId(userId, repo.getId());
            var link = existing.orElseGet(() -> imports.save(new RepositoryImport(
                    entities.getReference(User.class, userId), repo)));
            link.markUnavailable(false);
            return new Result(existing.isEmpty(), response(link));
        });
    }

    public Optional<RepositoryResponse> find(UUID userId, UUID id) {
        return imports.findByUserIdAndRepositoryId(userId, id).map(this::response);
    }

    public List<RepositoryResponse> list(UUID userId, List<RepositoryResponse> synced) {
        Map<Long, RepositoryResponse> results = new LinkedHashMap<>();
        for (var link : imports.findByUserIdOrderByImportedAtDescIdAsc(userId)) {
            var item = response(link);
            results.put(item.githubRepoId(), item);
        }
        for (var item : synced) results.putIfAbsent(item.githubRepoId(), item);
        return List.copyOf(results.values());
    }

    @Transactional
    public void remove(UUID userId, UUID id) {
        imports.delete(require(userId, id));
    }

    public RepositoryResponse refresh(UUID userId, UUID id) {
        var original = require(userId, id);
        long githubId = original.getRepository().getGithubRepoId();
        PublicRepo source;
        try {
            source = discovery.publicById(userId, githubId);
        } catch (NotFoundException ex) {
            // Leave personal imports intact but fail closed for shared source text.
            revoke(id, original.getId());
            throw ex;
        }
        return transactions.execute(tx -> {
            shared.lockGithubId(githubId);
            var link = require(userId, id);
            link.getRepository().refresh(source);
            link.markUnavailable(false);
            return response(link);
        });
    }

    public void revoke(UUID id, UUID linkId) {
        transactions.executeWithoutResult(tx -> {
            shared.lockById(id).ifPresent(repo -> {
                repo.revokeSources();
                chunks.invalidate(id);
                vectors.invalidate(id);
            });
            imports.findById(linkId).ifPresent(link -> link.markUnavailable(true));
        });
    }

    private RepositoryImport require(UUID userId, UUID id) {
        return imports.findByUserIdAndRepositoryId(userId, id)
                .orElseThrow(() -> new NotFoundException("Imported repository not found."));
    }

    private RepositoryResponse response(RepositoryImport link) {
        var r = link.getRepository();
        return new RepositoryResponse(r.getId(), r.getGithubRepoId(), r.getOwner(), r.getName(),
                r.getFullName(), false, r.getDefaultBranch(), r.getLanguage(), r.getHtmlUrl(),
                r.getDescription(), r.getIndexStatus(), r.getIndexedAt(), r.getChunkCount(),
                r.getFilesTotal(), r.getFilesProcessed(), r.getErrorMessage(), link.getImportedAt(),
                r.getCreatedAt(), r.getUpdatedAt(), r.getGithubUpdatedAt(), r.getOwnerAvatarUrl(),
                r.getStars(), r.getForks(), r.getSizeKb(), r.getVisibility(), r.isArchived(),
                r.getIndexedCommitSha(), link.isUnavailable(), r.getSourceCommitSha(), r.getSourceFetchedAt(), r.getSourceFileCount(),
                chunks.progress(r.getIndexingRun()), embeddings.status(r.getIndexingRun(), r.getEmbeddingModel()));
    }
}
