package com.codelensai.backend.repository;

import com.codelensai.backend.entity.SharedRepository;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

public interface SharedRepositoryRepository extends JpaRepository<SharedRepository, UUID> {
    Optional<SharedRepository> findByGithubRepoId(long githubRepoId);

    @org.springframework.data.jpa.repository.Lock(jakarta.persistence.LockModeType.PESSIMISTIC_WRITE)
    @Query("select r from SharedRepository r where r.id = ?1")
    Optional<SharedRepository> lockById(UUID id);

    @org.springframework.data.jpa.repository.Lock(jakarta.persistence.LockModeType.PESSIMISTIC_WRITE)
    java.util.List<SharedRepository> findByIndexingRunIsNotNullAndProgressAtBefore(java.time.Instant cutoff);

    // Serialize imports even when no row exists yet. PostgreSQL releases this at transaction end.
    @Query(value = "select 1 from pg_advisory_xact_lock(?1)", nativeQuery = true)
    int lockGithubId(long githubId);
}
