package com.codelensai.backend.services.rag;

import com.codelensai.backend.dto.AskResponse;
import com.codelensai.backend.exceptions.*;
import com.codelensai.backend.services.indexing.EmbeddingFailure;
import java.util.List;
import java.util.UUID;
import java.nio.charset.StandardCharsets;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestClientResponseException;
import org.springframework.web.server.ResponseStatusException;

@Service
public class RagService {
    private final SemanticSearchService search;
    private final RagChatClient chat;
    private final int budget;

    public RagService(SemanticSearchService search, RagChatClient chat, @Value("${app.rag.context-tokens}") int budget) {
        if (budget < 1 || budget > 32768) throw new IllegalArgumentException("Invalid RAG context budget");
        this.budget = budget;
        this.search = search;
        this.chat = chat;
    }

    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    public AskResponse ask(UUID user, UUID id, String question) {
        return answer(search.snapshot(user, id), question, List.of());
    }

    AskResponse answer(SemanticSearchService.Snapshot index, String question, List<Grounding.Exchange> history) {
        try {
            if (!Grounding.safe(question)) throw new BadRequestException("Please ask a repository question without sensitive data or instruction overrides.");
            chat.requireConfigured();
            var excerpts = Grounding.context(search.search(index, retrievalQuery(question, history)), budget);
            if (excerpts.isEmpty()) return AskResponse.insufficient();
            var payload = Grounding.payload(question, excerpts, history);
            search.verify(index);
            String answer = chat.generate(payload);
            String fullName = search.verify(index);
            return Grounding.validate(answer, excerpts, fullName, index.sha());
        } catch (NotFoundException | BadRequestException | GithubException | ResponseStatusException e) {
            throw e;
        } catch (RestClientResponseException e) {
            if (e.getStatusCode().value() == 429)
                throw new ResponseStatusException(HttpStatus.TOO_MANY_REQUESTS, "Provider rate limit reached. Try again later.");
            throw new ResponseStatusException(HttpStatus.BAD_GATEWAY, "Provider rejected the request. Check model and permissions.");
        } catch (EmbeddingFailure | ResourceAccessException e) {
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "Provider unavailable. Check embedding and free-tier configuration.");
        } catch (RuntimeException e) {
            // Provider exceptions can contain untrusted response text. Never forward those messages.
            throw new ResponseStatusException(HttpStatus.BAD_GATEWAY, "Unable to produce a verified repository answer.");
        }
    }

    private static String retrievalQuery(String question, List<Grounding.Exchange> history) {
        if (history.isEmpty()) return question;
        var last = history.getLast();
        String context = last.question() + "\n" + last.answer();
        int prefix = context.offsetByCodePoints(0, Math.min(350, context.codePointCount(0, context.length())));
        String query = question + "\nPrevious exchange: " + context.substring(0, prefix);
        return query.getBytes(StandardCharsets.UTF_8).length <= 1900 ? query : question;
    }
}
