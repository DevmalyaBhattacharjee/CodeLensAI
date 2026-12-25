package com.codelensai.backend.dto;


import java.time.Instant;
import java.util.UUID;

import com.codelensai.backend.entity.IndexStatus;
import com.fasterxml.jackson.annotation.JsonProperty;

public record RepositoryResponse(
        UUID id,
        Long githubRepoId,
        String owner,
        String name,
        String fullName,
        @JsonProperty("isPrivate") boolean isPrivate,
        String defaultBranch,
        String language,
        String htmlUrl,
        String description,
        IndexStatus indexStatus,
        Instant indexedAt,
        int chunkCount,
        int filesTotal,
        int filesProcessed,
        String errorMessage,
        Instant importedAt,
        Instant createdAt,
        Instant updatedAt,
        Instant githubUpdatedAt,
        String ownerAvatarUrl,
        Long stars,
        Long forks,
        Long size,
        String visibility,
        Boolean archived,
        String indexedCommitSha,
        boolean unavailable,
        String sourceCommitSha,
        Instant sourceFetchedAt,
        Integer sourceFileCount,
        ChunkProgress chunking,
        EmbeddingProgress embedding) {
}
