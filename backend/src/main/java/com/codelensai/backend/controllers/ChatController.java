package com.codelensai.backend.controllers;

import com.codelensai.backend.dto.ChatResponse.*;
import com.codelensai.backend.security.CurrentUser;
import com.codelensai.backend.services.rag.ChatService;
import com.fasterxml.jackson.annotation.JsonAlias;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import java.util.List;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/chat/sessions")
@RequiredArgsConstructor
public class ChatController {
    private final ChatService chat;
    private final CurrentUser current;

    public record Create(@NotNull UUID repositoryId, @Size(max = 120) String title) {}
    public record Rename(@NotBlank @Size(max = 120) String title) {}
    public record Send(@JsonAlias("question") @NotBlank @Size(max = 2000) String content,
                       @JsonAlias("clientMessageId") UUID requestId) {}

    @ModelAttribute
    void noCache(HttpServletResponse response) {
        response.setHeader("Cache-Control", "no-store");
    }

    private UUID user() {
        return current.require().getId();
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public Session create(@Valid @RequestBody Create request) {
        return chat.create(user(), request.repositoryId(), request.title());
    }

    @GetMapping
    public List<Session> list(@RequestParam UUID repositoryId) {
        return chat.list(user(), repositoryId);
    }

    @GetMapping("/{id}")
    public Session get(@PathVariable UUID id) {
        return chat.get(user(), id);
    }

    @PatchMapping("/{id}")
    public Session rename(@PathVariable UUID id, @Valid @RequestBody Rename request) {
        return chat.rename(user(), id, request.title());
    }

    @DeleteMapping("/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void delete(@PathVariable UUID id) {
        chat.delete(user(), id);
    }

    @GetMapping("/{id}/messages")
    public List<Message> history(@PathVariable UUID id, @RequestParam(defaultValue = "0") int page,
                                 @RequestParam(defaultValue = "50") int size) {
        return chat.history(user(), id, page, size);
    }

    @PostMapping("/{id}/messages")
    public Message send(@PathVariable UUID id, @Valid @RequestBody Send request) {
        return chat.send(user(), id, request.requestId(), request.content());
    }
}
