package com.codelensai.backend.controllers;


import com.codelensai.backend.services.RepositoryImportService;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.RequestBody;
import java.util.List;
import java.util.UUID;

import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import com.codelensai.backend.dto.IndexStatusResponse;
import com.codelensai.backend.dto.RepositoryResponse;
import com.codelensai.backend.security.CurrentUser;
import com.codelensai.backend.services.RepoService;
import com.codelensai.backend.services.indexing.IndexingService;
import lombok.RequiredArgsConstructor;

@RestController
@RequestMapping("/api/repos")
@RequiredArgsConstructor
public class RepoController {

    private final CurrentUser currentUser;
    private final RepoService repoService;

    private final IndexingService indexingService;

    private final RepositoryImportService imports;

    public record ImportRequest(@NotBlank @Size(max = 39) String owner, @NotBlank @Size(max = 100) String repo) {}

    @PostMapping("/import")
    public ResponseEntity<RepositoryResponse> importRepository(@Valid @RequestBody ImportRequest request) {
        var result = imports.importPublic(currentUser.require().getId(), request.owner(), request.repo());
        return ResponseEntity.status(result.created() ? HttpStatus.CREATED : HttpStatus.OK)
                .body(result.repository());
    }

    @DeleteMapping("/{id}")
    public ResponseEntity<Void> remove(@PathVariable UUID id) {
        imports.remove(currentUser.require().getId(), id);
        return ResponseEntity.noContent().build();
    }

    @PostMapping("/{id}/refresh")
    public RepositoryResponse refresh(@PathVariable UUID id) {
        return imports.refresh(currentUser.require().getId(), id);
    }

    @GetMapping
    public List<RepositoryResponse> list(
            @RequestParam(name = "refresh", defaultValue = "true") boolean refresh,
            @RequestParam(defaultValue = "false") boolean importedOnly) {
        UUID userId = currentUser.require().getId();
        if (importedOnly) return imports.list(userId, List.of());
        return imports.list(userId, refresh ? repoService.syncAndListRepos(userId) : repoService.listStored(userId));
    }

    @GetMapping("/{id}")
    public RepositoryResponse get(@PathVariable UUID id) {
        UUID userId = currentUser.require().getId();
        return imports.find(userId, id).orElseGet(() -> repoService.toResponse(repoService.requireOwned(id, userId)));
    }

    @PostMapping({"/{id}/index", "/{id}/reindex"})
    public ResponseEntity<IndexStatusResponse> index(@PathVariable UUID id) {
        return ResponseEntity.accepted().body(indexingService.startIndexing(id, currentUser.require().getId()));
    }

    @GetMapping("/{id}/status")
    public IndexStatusResponse status(@PathVariable UUID id) {
        UUID userId = currentUser.require().getId();
        return imports.find(userId, id).map(IndexStatusResponse::from)
                .orElseGet(() -> repoService.status(id, userId));
    }
}
