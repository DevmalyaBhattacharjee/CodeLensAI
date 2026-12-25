package com.codelensai.backend.repository;

import com.codelensai.backend.entity.ChatSession;
import jakarta.persistence.LockModeType;
import java.util.*;
import org.springframework.data.jpa.repository.*;

public interface ChatSessionRepository extends JpaRepository<ChatSession, UUID> {
    Optional<ChatSession> findByIdAndUserId(UUID id, UUID userId);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    Optional<ChatSession> findLockedByIdAndUserId(UUID id, UUID userId);

    List<ChatSession> findByUserIdAndMembershipIdOrderByUpdatedAtDescIdDesc(UUID userId, UUID membershipId);
}
