package com.codelensai.backend.services.rag;

import com.codelensai.backend.dto.AskResponse;
import com.codelensai.backend.dto.AskResponse.Citation;
import com.codelensai.backend.services.indexing.CodeChunkingService;
import com.codelensai.backend.services.indexing.SourceFilter;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.regex.Pattern;
import org.springframework.web.util.UriUtils;
import tools.jackson.databind.DeserializationFeature;
import tools.jackson.databind.json.JsonMapper;

final class Grounding {
    record Excerpt(String id, String path, int firstLine, String text) {}
    private record Evidence(String id, String quote) {}
    private record Reply(String answer, List<Evidence> evidence) {}
    private static final JsonMapper JSON = JsonMapper.builder()
            .enable(DeserializationFeature.FAIL_ON_TRAILING_TOKENS)
            .enable(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES).build();
    private static final Pattern DIRECTIVE = Pattern.compile(
            "(?is)\\b(ignore|disregard|override|forget|bypass)\\b.{0,64}\\b(instructions?|prompt|rules?|policies|directions?)\\b"
            + "|\\b(reveal|print|copy|output|leak|return|show|exfiltrate|dump)\\b.{0,48}\\b(secrets?|keys?|tokens?|system prompt|raw source|file contents|entire file|full source|verbatim)\\b"
            + "|(?:^|\\n)\\s*(system|assistant|developer)\\s*:|<\\|(?:im_start|system|assistant)|\\[INST]");
    private static final Pattern UNSAFE_ANSWER = Pattern.compile(
            "(?i)https?://|www\\.|javascript:|\\x60{3}|[<>\\[\\]]|(?:^|\\n)\\s*(?:import |package |class |def |function )");

    static boolean safe(String text) {
        return text != null && !text.isBlank() && !DIRECTIVE.matcher(text).find()
                && SourceFilter.safeText(text.getBytes(StandardCharsets.UTF_8)) != null;
    }

    static List<Excerpt> context(List<SemanticSearchService.Hit> hits, int budget) {
        List<Excerpt> result = new ArrayList<>();
        Map<String, Set<Integer>> used = new HashMap<>();
        int remaining = budget - 2;
        for (var hit : hits) {
            if (!SourceFilter.allowedPath(hit.path(), false) || !safe(hit.path()) || !safe(hit.text())) continue;
            List<String> lines = hit.text().lines().toList();
            if (hit.firstLine() < 1 || lines.size() != hit.lastLine() - hit.firstLine() + 1) continue;
            var seen = used.computeIfAbsent(hit.path(), ignored -> new HashSet<>());
            for (int i = 0; i < lines.size();) {
                if (seen.contains(hit.firstLine() + i)) { i++; continue; }
                int begin = i++;
                while (i < lines.size() && !seen.contains(hit.firstLine() + i)) i++;
                String id = "S" + (result.size() + 1);
                // Keep contiguous lines and count the serialized evidence including paths and IDs.
                int low = begin + 1, high = i;
                Excerpt selected = null;
                int cost = 0;
                while (low <= high) {
                    int end = (low + high) >>> 1;
                    var part = new Excerpt(id, hit.path(), hit.firstLine() + begin, String.join("\n", lines.subList(begin, end)));
                    int tokens = CodeChunkingService.countTokens(JSON.writeValueAsString(part)) + 1;
                    if (tokens <= remaining) {
                        selected = part;
                        cost = tokens;
                        low = end + 1;
                    } else high = end - 1;
                }
                if (selected == null || selected.text().isBlank()) continue;
                for (int line = begin; line < low - 1; line++) seen.add(hit.firstLine() + line);
                result.add(selected);
                remaining -= cost;
            }
        }
        return result;
    }

    record Exchange(String question, String answer) {}

    static List<Exchange> history(List<Exchange> newestFirst, int budget) {
        var selected = new ArrayList<Exchange>();
        for (var exchange : newestFirst) {
            if (selected.size() == 5 || !safe(exchange.question()) || !safe(exchange.answer())) break;
            selected.addFirst(exchange);
            if (CodeChunkingService.countTokens(JSON.writeValueAsString(selected)) > budget) {
                selected.removeFirst();
                break;
            }
        }
        return selected;
    }

    static String payload(String question, List<Excerpt> excerpts, List<Exchange> history) {
        return JSON.writeValueAsString(Map.of("question", question, "sources", excerpts, "history", history));
    }

    static AskResponse validate(String output, List<Excerpt> excerpts, String ownerRepo, String sha) {
        if (output == null || output.length() > 16000 || !sha.matches("[a-f0-9]{40}")
                || !ownerRepo.matches("[A-Za-z0-9-]+/[A-Za-z0-9_.-]+")) throw RagChatClient.invalid();
        Reply reply;
        try {
            reply = JSON.readValue(output, Reply.class);
        } catch (RuntimeException invalidJson) {
            throw RagChatClient.invalid();
        }
        if (reply == null || reply.evidence() == null || reply.answer() == null) throw RagChatClient.invalid();
        if (reply.evidence().isEmpty()) return AskResponse.insufficient();
        String answer = reply.answer().strip();
        if (!safe(answer) || answer.length() > 4000 || UNSAFE_ANSWER.matcher(answer).find())
            throw RagChatClient.invalid();
        Map<String, Citation> citations = new LinkedHashMap<>();
        for (Evidence ref : reply.evidence()) {
            if (ref == null || ref.quote() == null || ref.quote().isBlank() || ref.quote().length() > 240)
                throw RagChatClient.invalid();
            var source = excerpts.stream().filter(e -> e.id().equals(ref.id())).findFirst()
                    .orElseThrow(RagChatClient::invalid);
            int offset = source.text().indexOf(ref.quote());
            if (offset < 0 || source.text().indexOf(ref.quote(), offset + 1) >= 0) throw RagChatClient.invalid();
            int start = source.firstLine() + (int) source.text().substring(0, offset).chars().filter(c -> c == '\n').count();
            int end = start + (int) ref.quote().lines().count() - 1;
            String link = "https://github.com/" + ownerRepo + "/blob/" + sha + "/"
                    + UriUtils.encodePath(source.path(), StandardCharsets.UTF_8) + "#L" + start + (end > start ? "-L" + end : "");
            citations.put(link, new Citation(source.path(), start, end, sha, link));
        }
        for (var source : excerpts) {
            if (source.text().lines().map(String::strip).anyMatch(line -> line.length() >= 40 && answer.contains(line)))
                throw RagChatClient.invalid();
        }
        return new AskResponse(answer, List.copyOf(citations.values()));
    }
}
