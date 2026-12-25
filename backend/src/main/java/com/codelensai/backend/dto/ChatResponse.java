package com.codelensai.backend.dto;

import com.codelensai.backend.entity.ChatMessage;
import com.codelensai.backend.entity.ChatSession;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

public final class ChatResponse {
    private ChatResponse() {}

    public record Session(UUID id, UUID repositoryId, String commitSha, String title,
                          Instant createdAt, Instant updatedAt) {
        public static Session of(ChatSession s) {
            return new Session(s.getId(), s.getRepositoryId(), s.getCommitSha(),
                    s.getTitle() == null ? "New conversation" : s.getTitle(), s.getCreatedAt(), s.getUpdatedAt());
        }
    }

    public record Message(UUID id, UUID requestId, ChatMessage.Role role, String content,
                          List<AskResponse.Citation> citations, ChatMessage.Status status, Instant createdAt) {
        public static Message of(ChatMessage m) {
            return new Message(m.getId(), m.getRequestId(), m.getRole(), m.getContent(),
                    m.evidence(), m.getStatus(), m.getCreatedAt());
        }
    }
}
