package com.codelensai.backend.services.rag;

import com.codelensai.backend.dto.ChatResponse.*;
import com.codelensai.backend.entity.ChatMessage;
import com.codelensai.backend.entity.ChatMessage.*;
import com.codelensai.backend.entity.ChatSession;
import com.codelensai.backend.entity.RepositoryImport;
import com.codelensai.backend.exceptions.BadRequestException;
import com.codelensai.backend.exceptions.NotFoundException;
import com.codelensai.backend.repository.*;
import com.codelensai.backend.services.rag.SemanticSearchService.Snapshot;
import java.time.Instant;
import java.util.*;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.domain.PageRequest;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.server.ResponseStatusException;

@Service
@Transactional(propagation = Propagation.NOT_SUPPORTED)
public class ChatService {
    private final ChatSessionRepository sessions;
    private final ChatMessageRepository messages;
    private final RepositoryImportRepository imports;
    private final SemanticSearchService search;
    private final RagService rag;
    private final TransactionTemplate tx;
    private final int budget;

    public ChatService(ChatSessionRepository sessions, ChatMessageRepository messages,
                       RepositoryImportRepository imports, SemanticSearchService search, RagService rag,
                       TransactionTemplate tx, @Value("${app.chat.history-tokens}") int budget) {
        this.sessions = sessions;
        this.messages = messages;
        this.imports = imports;
        this.search = search;
        this.rag = rag;
        this.tx = tx;
        if (budget < 0 || budget > 16384) throw new IllegalArgumentException("Invalid chat history budget");
        this.budget = budget;
    }

    private static NotFoundException missing() {
        return new NotFoundException("Conversation not found.");
    }

    private static ResponseStatusException conflict(String reason) {
        return new ResponseStatusException(HttpStatus.CONFLICT, reason);
    }

    private Snapshot published(UUID user, UUID repo) {
        var index = search.snapshot(user, repo);
        search.verify(index);
        return index;
    }

    private ChatSession owned(UUID user, UUID id) {
        return sessions.findByIdAndUserId(id, user).orElseThrow(ChatService::missing);
    }

    private Snapshot authorize(UUID user, UUID id, boolean requirePin) {
        var session = owned(user, id);
        var index = published(user, session.getRepositoryId());
        if (!index.link().equals(session.getMembership().getId())) throw missing();
        if (requirePin && !index.sha().equals(session.getCommitSha()))
            throw conflict("The published commit changed. Start a new conversation.");
        return index;
    }

    private ChatSession lock(Snapshot index, UUID id) {
        var session = sessions.findLockedByIdAndUserId(id, index.user()).orElseThrow(ChatService::missing);
        if (!session.getMembership().getId().equals(index.link())) throw missing();
        return session;
    }

    private static String title(String value) {
        if (value == null) return null;
        String text = value.strip().replaceAll("\\s+", " ");
        if (!Grounding.safe(text)) throw new BadRequestException("Invalid conversation title.");
        return text;
    }

    public Session create(UUID user, UUID repo, String title) {
        var index = published(user, repo);
        return tx.execute(status -> {
            if (!index.equals(search.snapshot(user, repo))) throw conflict("Published index changed.");
            RepositoryImport membership = imports.findByUserIdAndRepositoryId(user, repo)
                    .filter(i -> i.getId().equals(index.link()) && !i.isUnavailable()).orElseThrow(ChatService::missing);
            return Session.of(sessions.save(new ChatSession(membership, index.sha(), title(title))));
        });
    }

    public List<Session> list(UUID user, UUID repo) {
        var index = published(user, repo);
        return sessions.findByUserIdAndMembershipIdOrderByUpdatedAtDescIdDesc(user, index.link())
                .stream().map(Session::of).toList();
    }

    public Session get(UUID user, UUID id) {
        authorize(user, id, true);
        return Session.of(owned(user, id));
    }

    public Session rename(UUID user, UUID id, String title) {
        var index = authorize(user, id, true);
        return tx.execute(status -> {
            var session = lock(index, id);
            session.rename(title(title));
            return Session.of(session);
        });
    }

    public void delete(UUID user, UUID id) {
        var index = authorize(user, id, false);
        tx.executeWithoutResult(status -> sessions.delete(lock(index, id)));
    }

    public List<Message> history(UUID user, UUID id, int page, int size) {
        if (page < 0 || size < 1 || size > 100 || (long) page * size > Integer.MAX_VALUE)
            throw new BadRequestException("Use a non-negative page and size between 1 and 100.");
        authorize(user, id, true);
        return messages.findBySessionIdOrderByPositionAsc(id, PageRequest.of(page, size))
                .stream().map(Message::of).toList();
    }

    private List<Grounding.Exchange> context(UUID id) {
        var rows = messages.findTop10BySessionIdAndStatusOrderByPositionDesc(id, Status.COMPLETED);
        var exchanges = new ArrayList<Grounding.Exchange>();
        for (int i = 0; i + 1 < rows.size(); i += 2) {
            var answer = rows.get(i);
            var question = rows.get(i + 1);
            if (answer.getRole() != Role.ASSISTANT || question.getRole() != Role.USER
                    || !answer.getRequestId().equals(question.getRequestId())) break;
            exchanges.add(new Grounding.Exchange(question.getContent(), answer.getContent()));
        }
        return Grounding.history(exchanges, budget);
    }

    private record Turn(UUID key, Message replay) {}

    // Serialize only local state transitions. Each request key owns one question and at most one answer.
    private Turn reserve(Snapshot index, UUID id, UUID key, String question) {
        var session = lock(index, id);
        var last = messages.findFirstBySessionIdAndRoleOrderByPositionDesc(id, Role.USER).orElse(null);
        var prior = key == null ? last : messages.findBySessionIdAndRequestIdAndRole(id, key, Role.USER).orElse(null);
        if (prior != null && key != null && !prior.getContent().equals(question))
            throw conflict("Request ID already used for another question.");
        if (prior != null && prior.getContent().equals(question) && prior.getStatus() == Status.COMPLETED) {
            var answer = messages.findBySessionIdAndRequestIdAndRole(id, prior.getRequestId(), Role.ASSISTANT)
                    .orElseThrow(ChatService::missing);
            return new Turn(prior.getRequestId(), Message.of(answer));
        }
        if (last != null && last.getStatus() == Status.PENDING) {
            if (last.getCreatedAt().isAfter(Instant.now().minusSeconds(600)))
                throw conflict("A question is already processing.");
            last.finish(false);
        }
        if (key != null && prior != null) throw conflict("Use a new request ID to retry a failed question.");
        if (session.getTitle() == null) {
            var text = title(question);
            session.rename(text.substring(0, text.offsetByCodePoints(0, Math.min(80, text.codePointCount(0, text.length())))));
        }
        UUID request = key == null ? UUID.randomUUID() : key;
        messages.save(new ChatMessage(session, request, Role.USER, question, List.of()));
        return new Turn(request, null);
    }

    public Message send(UUID user, UUID id, UUID key, String content) {
        var index = authorize(user, id, true);
        String question = content.strip();
        if (!Grounding.safe(question)) throw new BadRequestException("Invalid or unsafe question.");
        var turn = tx.execute(status -> reserve(index, id, key, question));
        if (turn.replay() != null) return turn.replay();
        try {
            var result = rag.answer(index, question, context(id));
            search.verify(index);
            return tx.execute(status -> {
                var session = lock(index, id);
                if (!index.equals(search.snapshot(user, index.id()))) throw conflict("Published index changed.");
                var pending = messages.findBySessionIdAndRequestIdAndRole(id, turn.key(), Role.USER)
                        .filter(m -> m.getStatus() == Status.PENDING).orElseThrow(ChatService::missing);
                pending.finish(true);
                return Message.of(messages.save(new ChatMessage(session, turn.key(), Role.ASSISTANT,
                        result.answer(), result.citations())));
            });
        } catch (RuntimeException failure) {
            tx.executeWithoutResult(status -> sessions.findLockedByIdAndUserId(id, user).ifPresent(session ->
                    messages.findBySessionIdAndRequestIdAndRole(id, turn.key(), Role.USER)
                            .filter(m -> m.getStatus() == Status.PENDING).ifPresent(m -> m.finish(false))));
            throw failure;
        }
    }
}
