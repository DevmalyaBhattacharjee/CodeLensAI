package com.codelensai.backend.entity;

import com.codelensai.backend.dto.AskResponse.Citation;
import jakarta.persistence.*;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import lombok.Getter;
import org.hibernate.annotations.OnDelete;
import org.hibernate.annotations.OnDeleteAction;
import tools.jackson.databind.json.JsonMapper;

@Entity
@Getter
@Table(name = "chat_messages", uniqueConstraints = {
        @UniqueConstraint(columnNames = {"session_id", "request_id", "role"}),
        @UniqueConstraint(columnNames = {"session_id", "ordinal_number"})})
public class ChatMessage {
    public enum Role { USER, ASSISTANT }
    public enum Status { PENDING, COMPLETED, FAILED }
    private static final JsonMapper JSON = JsonMapper.builder().build();

    @Id @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;
    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "session_id", updatable = false)
    @OnDelete(action = OnDeleteAction.CASCADE)
    private ChatSession session;
    @Column(name = "request_id", nullable = false)
    private UUID requestId;
    @Column(name = "ordinal_number", nullable = false)
    private long position;
    @Enumerated(EnumType.STRING) @Column(nullable = false)
    private Role role;
    @Column(nullable = false, columnDefinition = "text")
    private String content;
    @Column(nullable = false, columnDefinition = "text")
    private String citations;
    @Enumerated(EnumType.STRING) @Column(nullable = false)
    private Status status;
    @Column(nullable = false)
    private Instant createdAt = Instant.now();

    protected ChatMessage() {}

    public ChatMessage(ChatSession session, UUID requestId, Role role, String content, List<Citation> evidence) {
        this.session = session;
        this.position = session.nextPosition();
        this.requestId = requestId;
        this.role = role;
        this.content = content;
        citations = JSON.writeValueAsString(evidence);
        status = role == Role.USER ? Status.PENDING : Status.COMPLETED;
    }

    public List<Citation> evidence() {
        return List.of(JSON.readValue(citations, Citation[].class));
    }

    public void finish(boolean success) {
        status = success ? Status.COMPLETED : Status.FAILED;
    }
}
