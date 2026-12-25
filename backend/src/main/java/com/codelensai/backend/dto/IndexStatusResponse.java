package com.codelensai.backend.dto;



import java.time.Instant;
import java.util.UUID;

import com.codelensai.backend.entity.IndexStatus;

public record IndexStatusResponse(
        UUID repositoryId,
        IndexStatus indexStatus,
        int filesTotal,
        int filesProcessed,
        int chunkCount,
        Instant indexedAt,
        String errorMessage,
        String sourceCommitSha,
        Instant sourceFetchedAt,
        Integer sourceFileCount,
        ChunkProgress chunking,
        EmbeddingProgress embedding) {
    public static IndexStatusResponse from(RepositoryResponse r) {
        return new IndexStatusResponse(r.id(), r.indexStatus(), r.filesTotal(), r.filesProcessed(),
                r.chunkCount(), r.indexedAt(), r.errorMessage(), r.sourceCommitSha(),
                r.sourceFetchedAt(), r.sourceFileCount(), r.chunking(), r.embedding());
    }
}
