package com.codelensai.backend.entity;

import jakarta.persistence.*;
import java.time.Instant;
import java.util.UUID;
import lombok.Getter;
import org.hibernate.annotations.OnDelete;
import org.hibernate.annotations.OnDeleteAction;

@Entity
@Getter
@Table(name = "chat_sessions", indexes = {
        @Index(name = "ix_chat_owner_repo", columnList = "user_id, repository_id, updated_at"),
        @Index(name = "ix_chat_import", columnList = "import_id")})
public class ChatSession {
    @Id @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;
    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "import_id", updatable = false)
    @OnDelete(action = OnDeleteAction.CASCADE)
    private RepositoryImport membership;
    @Column(name = "user_id", nullable = false, updatable = false)
    private UUID userId;
    @Column(name = "repository_id", nullable = false, updatable = false)
    private UUID repositoryId;
    @Column(nullable = false, length = 40, updatable = false)
    private String commitSha;
    @Column(length = 120)
    private String title;
    @Column(nullable = false)
    private Instant createdAt = Instant.now();
    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt = createdAt;
    private long sequenceNumber;

    protected ChatSession() {}

    public ChatSession(RepositoryImport membership, String sha, String title) {
        this.membership = membership;
        userId = membership.getUser().getId();
        repositoryId = membership.getRepository().getId();
        commitSha = sha;
        this.title = title;
    }

    public void rename(String value) {
        title = value;
        updatedAt = Instant.now();
    }

    public long nextPosition() {
        updatedAt = Instant.now();
        return ++sequenceNumber;
    }
}
