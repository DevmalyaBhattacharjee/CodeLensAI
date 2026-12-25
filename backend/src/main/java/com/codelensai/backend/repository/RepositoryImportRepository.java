package com.codelensai.backend.repository;

import com.codelensai.backend.entity.RepositoryImport;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;

public interface RepositoryImportRepository extends JpaRepository<RepositoryImport, UUID> {
    @EntityGraph(attributePaths = "repository")
    Optional<RepositoryImport> findByUserIdAndRepositoryId(UUID userId, UUID repositoryId);

    @EntityGraph(attributePaths = "repository")
    List<RepositoryImport> findByUserIdOrderByImportedAtDescIdAsc(UUID userId);
}
