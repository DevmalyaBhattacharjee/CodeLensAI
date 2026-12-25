package com.codelensai.backend.entity;

import jakarta.persistence.*;
import java.time.Instant;
import java.util.UUID;
import lombok.Getter;

@Entity
@Table(name = "repository_imports",
        uniqueConstraints = @UniqueConstraint(columnNames = {"user_id", "repository_id"}),
        indexes = @Index(name = "ix_imports_user_time", columnList = "user_id, imported_at"))
@Getter
public class RepositoryImport {
    @Id @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "user_id", updatable = false)
    private User user;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "repository_id", updatable = false)
    private SharedRepository repository;

    @Column(name = "imported_at", nullable = false, updatable = false)
    private Instant importedAt = Instant.now();
    @Column(nullable = false)
    private Instant updatedAt = importedAt;
    private boolean unavailable;

    protected RepositoryImport() {}

    public RepositoryImport(User user, SharedRepository repository) {
        this.user = user;
        this.repository = repository;
    }

    public void markUnavailable(boolean value) {
        unavailable = value;
        updatedAt = Instant.now();
    }
}
