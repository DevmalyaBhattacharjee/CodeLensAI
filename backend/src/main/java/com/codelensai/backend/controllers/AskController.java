package com.codelensai.backend.controllers;

import com.codelensai.backend.dto.AskResponse;
import com.codelensai.backend.security.CurrentUser;
import com.codelensai.backend.services.rag.RagService;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;

@RestController
@RequiredArgsConstructor
public class AskController {
    private final CurrentUser currentUser;
    private final RagService rag;

    public record Request(@NotBlank @Size(max = 2000) String question) {}

    @PostMapping("/api/repos/{id}/ask")
    public AskResponse ask(@PathVariable UUID id, @Valid @RequestBody Request request) {
        return rag.ask(currentUser.require().getId(), id, request.question().strip());
    }
}
