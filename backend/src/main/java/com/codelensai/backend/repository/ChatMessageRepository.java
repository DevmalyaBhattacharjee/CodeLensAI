package com.codelensai.backend.repository;

import com.codelensai.backend.entity.ChatMessage;
import com.codelensai.backend.entity.ChatMessage.*;
import java.util.*;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;

public interface ChatMessageRepository extends JpaRepository<ChatMessage, UUID> {
    List<ChatMessage> findBySessionIdOrderByPositionAsc(UUID sessionId, Pageable page);
    List<ChatMessage> findTop10BySessionIdAndStatusOrderByPositionDesc(UUID sessionId, Status status);
    Optional<ChatMessage> findFirstBySessionIdAndRoleOrderByPositionDesc(UUID sessionId, Role role);
    Optional<ChatMessage> findBySessionIdAndRequestIdAndRole(UUID sessionId, UUID requestId, Role role);
}
