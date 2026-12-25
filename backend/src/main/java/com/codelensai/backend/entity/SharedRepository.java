package com.codelensai.backend.entity;

import com.codelensai.backend.dto.DiscoveryResponse.PublicRepo;
import jakarta.persistence.*;
import java.time.Instant;
import java.util.UUID;
import lombok.Getter;
import org.hibernate.annotations.DynamicUpdate;

@Entity
@Table(name = "shared_repositories")
@Getter
@DynamicUpdate
public class SharedRepository {
    @Id @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    @Column(nullable = false, unique = true, updatable = false)
    private long githubRepoId;

    @Column(nullable = false)
    private String owner;
    @Column(nullable = false)
    private String name;
    @Column(nullable = false)
    private String fullName;
    @Column(columnDefinition = "text")
    private String ownerAvatarUrl;
    @Column(columnDefinition = "text")
    private String description;
    @Column(nullable = false, columnDefinition = "text")
    private String htmlUrl;
    @Column(nullable = false)
    private String defaultBranch;
    private String language;
    private long stars;
    private long forks;
    private long sizeKb;
    @Column(nullable = false)
    private String visibility;
    private boolean archived;
    @Column(nullable = false)
    private Instant githubUpdatedAt;
    @Column(nullable = false, updatable = false)
    private Instant createdAt = Instant.now();
    @Column(nullable = false)
    private Instant updatedAt;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private IndexStatus indexStatus = IndexStatus.NOT_INDEXED;
    private String indexedCommitSha;
    private String embeddingModel;
    private Instant indexedAt;
    @Column(columnDefinition = "text")
    private String errorMessage;
    private int chunkCount;
    private int filesTotal;
    private int filesProcessed;

    private UUID indexingRun;
    private Instant progressAt;
    private String pendingCommitSha;
    private String sourceCommitSha;
    private Instant sourceFetchedAt;
    private Integer sourceFileCount;

    // Internal staging only. Never include text or file paths in a repository response.
    @Getter(lombok.AccessLevel.NONE)
    @ElementCollection
    @CollectionTable(name = "repository_sources", joinColumns = @JoinColumn(name = "repository_id"))
    @MapKeyColumn(name = "path", length = 1024)
    @Column(name = "content", nullable = false, columnDefinition = "text")
    private java.util.Map<String, String> sources = new java.util.HashMap<>();

    public void queue(UUID run) {
        indexingRun = run;
        indexStatus = IndexStatus.PENDING;
        progressAt = Instant.now();
        filesTotal = filesProcessed = 0;
        pendingCommitSha = null;
        errorMessage = null;
    }

    public void progress(String sha, int total, int processed) {
        indexStatus = IndexStatus.INDEXING;
        pendingCommitSha = sha;
        filesTotal = total;
        filesProcessed = processed;
        progressAt = Instant.now();
    }

    public void replaceSources(java.util.Map<String, String> files) {
        sources.clear();
        sources.putAll(files);
    }

    public void prepared(int count, String model) {
        sourceCommitSha = pendingCommitSha;
        pendingCommitSha = null;
        sourceFileCount = sources.size();
        chunkCount = count;
        sourceFetchedAt = Instant.now();
        embeddingModel = model;
        indexedAt = model == null ? null : sourceFetchedAt;
        indexedCommitSha = model == null ? null : sourceCommitSha;
        indexStatus = model == null ? IndexStatus.NOT_INDEXED : IndexStatus.READY;
        indexingRun = null;
    }

    public void fail(String message) {
        indexStatus = IndexStatus.FAILED;
        pendingCommitSha = null;
        errorMessage = message;
        indexingRun = null;
    }

    public void revokeSources() {
        if (indexingRun != null || sourceFetchedAt != null) {
            sources.clear();
            sourceFetchedAt = null;
            sourceCommitSha = null;
            sourceFileCount = 0;
            chunkCount = 0;
            indexedAt = null;
            indexedCommitSha = null;
            embeddingModel = null;
            fail("Public access could not be verified. Refresh the repository before retrying.");
        }
    }

    protected SharedRepository() {}

    public SharedRepository(PublicRepo source) {
        githubRepoId = source.githubRepoId();
        refresh(source);
    }

    public void refresh(PublicRepo source) {
        if (githubRepoId != source.githubRepoId() || !"public".equals(source.visibility())) {
            throw new IllegalArgumentException("Expected the same public repository");
        }
        owner = source.owner();
        name = source.name();
        fullName = source.fullName();
        ownerAvatarUrl = source.ownerAvatarUrl();
        description = source.description();
        htmlUrl = source.htmlUrl();
        defaultBranch = source.defaultBranch();
        language = source.language();
        stars = source.stars();
        forks = source.forks();
        sizeKb = source.size();
        visibility = source.visibility();
        archived = source.archived();
        githubUpdatedAt = source.updatedAt();
        updatedAt = Instant.now();
    }
}
