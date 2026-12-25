package com.codelensai.backend.controllers;

import com.codelensai.backend.dto.ProviderStatus;
import com.codelensai.backend.security.CurrentUser;
import com.codelensai.backend.services.indexing.SourceEmbeddingModel;
import com.codelensai.backend.services.rag.RagChatClient;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
public class SettingsController {
    public record Limits(int maxFiles, long maxFileBytes, long maxTotalBytes, int chunkSize, int chunkOverlap) {}
    public record Settings(ProviderStatus chat, ProviderStatus embeddings, Limits indexing) {}

    private final CurrentUser current;
    private final RagChatClient chat;
    private final SourceEmbeddingModel embeddings;
    private final Limits limits;

    public SettingsController(CurrentUser current, RagChatClient chat, SourceEmbeddingModel embeddings,
            @Value("${app.indexing.max-files}") int files,
            @Value("${app.indexing.max-file-bytes}") long fileBytes,
            @Value("${app.indexing.max-total-bytes}") long totalBytes,
            @Value("${app.indexing.chunk-size}") int size,
            @Value("${app.indexing.chunk-overlap}") int overlap) {
        this.current = current;
        this.chat = chat;
        this.embeddings = embeddings;
        this.limits = new Limits(files, fileBytes, totalBytes, size, overlap);
    }

    @GetMapping("/api/settings")
    public ResponseEntity<Settings> settings() {
        current.require();
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .body(new Settings(chat.status(), embeddings.status(), limits));
    }
}
