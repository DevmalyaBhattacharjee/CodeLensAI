package com.codelensai.backend.entity;

import jakarta.persistence.*;
import java.time.Instant;
import java.util.UUID;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;
import org.hibernate.annotations.OnDelete;
import org.hibernate.annotations.OnDeleteAction;

@Entity
@Table(name = "code_chunks",
        uniqueConstraints = @UniqueConstraint(name = "uq_chunk_location",
                columnNames = {"repository_id", "commit_sha", "file_path", "chunk_index"}),
        indexes = {@Index(name = "ix_chunks_run", columnList = "repository_id, indexing_run"),
                @Index(name = "ix_chunks_hash", columnList = "content_hash")})
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class CodeChunk {
    @Id @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "repository_id", nullable = false)
    @OnDelete(action = OnDeleteAction.CASCADE)
    private SharedRepository repository;

    @Column(name = "indexing_run", nullable = false)
    private UUID indexingRun;
    @Column(name = "commit_sha", nullable = false, length = 64)
    private String commitSha;
    @Column(name = "file_path", nullable = false, length = 1024)
    private String filePath;
    @Column(nullable = false)
    private String language;
    @Column(nullable = false, columnDefinition = "text")
    private String content;
    @Column(name = "chunk_index", nullable = false)
    private int chunkIndex;
    private int startLine;
    private int endLine;
    @Column(name = "content_hash", nullable = false, length = 64)
    private String contentHash;
    private int tokenCount;
    @Column(nullable = false, updatable = false)
    private Instant createdAt = Instant.now();

    public CodeChunk(SharedRepository repository, UUID run, String sha, String path, String language,
                     String content, int index, int firstLine, int lastLine, String hash, int tokens) {
        this.repository = repository;
        this.indexingRun = run;
        this.commitSha = sha;
        this.filePath = path;
        this.language = language;
        this.content = content;
        this.chunkIndex = index;
        this.startLine = firstLine;
        this.endLine = lastLine;
        this.contentHash = hash;
        this.tokenCount = tokens;
    }
}
