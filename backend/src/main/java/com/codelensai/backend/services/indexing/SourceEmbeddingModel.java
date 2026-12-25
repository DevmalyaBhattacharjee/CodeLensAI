package com.codelensai.backend.services.indexing;

import java.net.http.HttpClient;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.List;
import com.codelensai.backend.dto.ProviderStatus;
import java.util.Map;
import java.util.stream.IntStream;
import org.springframework.ai.document.Document;
import org.springframework.ai.embedding.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;

// Only the embedding operation is exposed. No provider auto-configuration or fallback.
@Component
public class SourceEmbeddingModel implements EmbeddingModel {
    static final int DIMENSIONS = 768;
    private static final String GOOGLE = "https://generativelanguage.googleapis.com/v1beta/models/";
    private static final String OLLAMA = "http://127.0.0.1:";
    private static final String LOCAL = "nomic-embed-text:latest";
    private final RestClient client;
    private final String provider, model, key, project, keyId, accessToken;
    private final int port;

    public record Profile(String identity, int limit) {}
    private record Tags(List<Tag> models) {}
    private record Tag(String name, String digest) {}
    private record Info(Map<String, Object> model_info, List<String> capabilities) {}
    private record LocalResult(String model, List<float[]> embeddings) {}
    private record GoogleInfo(String name, String version, int inputTokenLimit, List<String> supportedGenerationMethods) {}
    private record GoogleVector(float[] values) {}
    private record GoogleResult(List<GoogleVector> embeddings) {}
    private record Billing(Boolean billingEnabled, String billingAccountName) {}
    private record Key(String keyString) {}

    @Autowired
    public SourceEmbeddingModel(@Value("${app.embeddings.provider}") String provider,
            @Value("${app.embeddings.gemini-model}") String model,
            @Value("${GEMINI_API_KEY:}") String key, @Value("${GEMINI_PROJECT_NUMBER:}") String project,
            @Value("${GEMINI_KEY_ID:}") String keyId, @Value("${GEMINI_BILLING_CHECK_TOKEN:}") String accessToken,
            @Value("${app.embeddings.ollama-port}") int port) {
        this(http(), provider, model, key, project, keyId, accessToken, port);
    }

    SourceEmbeddingModel(RestClient client, String provider, String model, String key, String project,
                         String keyId, String accessToken, int port) {
        this.client = client;
        this.provider = provider;
        this.model = model;
        this.key = key;
        this.project = project;
        this.keyId = keyId;
        this.accessToken = accessToken;
        this.port = port;
    }

    public static RestClient http() {
        var factory = new JdkClientHttpRequestFactory(HttpClient.newBuilder()
                .connectTimeout(Duration.ofSeconds(5)).followRedirects(HttpClient.Redirect.NEVER).build());
        factory.setReadTimeout(Duration.ofSeconds(40));
        return RestClient.builder().requestFactory(factory).build();
    }

    public boolean disabled() { return "disabled".equals(provider); }

    public String configurationError() {
        return switch (provider) {
            case "disabled" -> "Embeddings disabled. Configure a local or verified free-tier provider.";
            case "ollama" -> port > 0 && port <= 65535 ? null : "Invalid Ollama port.";
            case "gemini" -> !List.of("gemini-embedding-2", "gemini-embedding-001").contains(model)
                    ? "Unsupported Gemini embedding model."
                    : !hasVerificationSettings()
                    ? "Missing Gemini key or free-tier verification settings." : null;
            default -> "Unknown embedding provider.";
        };
    }

    private void requireConfigured() {
        if (configurationError() != null) throw new EmbeddingFailure(configurationError());
    }

    public boolean hasVerificationSettings() {
        return !key.isBlank() && project.matches("[0-9]+") && keyId.matches("[a-zA-Z0-9_-]+") && !accessToken.isBlank();
    }

    public ProviderStatus status() {
        return switch (provider) {
            case "ollama" -> new ProviderStatus(provider, LOCAL, configurationError() == null);
            case "gemini" -> new ProviderStatus(provider, model.matches("gemini-embedding-(001|2)") ? model : null,
                    configurationError() == null);
            default -> ProviderStatus.inactive(provider);
        };
    }

    public void verifyFreeProject() {
        if (!hasVerificationSettings())
            throw new EmbeddingFailure("Missing Gemini key or free-tier verification settings.");
        var billing = client.get().uri("https://cloudbilling.googleapis.com/v1/projects/{p}/billingInfo", project)
                .headers(h -> h.setBearerAuth(accessToken)).retrieve().body(Billing.class);
        if (billing == null || !Boolean.FALSE.equals(billing.billingEnabled())
                || (billing.billingAccountName() != null && !billing.billingAccountName().isBlank()))
            throw new EmbeddingFailure("Gemini requires a project with billing disconnected.");
        var actual = client.get().uri("https://apikeys.googleapis.com/v2/projects/{p}/locations/global/keys/{k}/keyString",
                        project, keyId).headers(h -> h.setBearerAuth(accessToken)).retrieve().body(Key.class);
        if (actual == null || !key.equals(actual.keyString()))
            throw new EmbeddingFailure("Gemini key does not match the verified project.");
    }

    public Profile inspect() {
        requireConfigured();
        if ("ollama".equals(provider)) {
            var tags = client.get().uri(OLLAMA + port + "/api/tags").retrieve().body(Tags.class);
            if (tags == null || tags.models() == null) throw new EmbeddingFailure("Cannot verify local models.");
            var tag = tags.models().stream().filter(t -> LOCAL.equals(t.name())).findFirst()
                    .orElseThrow(() -> new EmbeddingFailure("Install nomic-embed-text locally in Ollama."));
            var info = client.post().uri(OLLAMA + port + "/api/show").body(Map.of("model", LOCAL))
                    .retrieve().body(Info.class);
            if (tag.digest() == null || !tag.digest().matches("[a-f0-9]{64}") || info == null
                    || info.capabilities() == null || !info.capabilities().contains("embedding")
                    || info.model_info() == null
                    || !(info.model_info().get("nomic-bert.embedding_length") instanceof Number dim)
                    || dim.intValue() != DIMENSIONS
                    || !(info.model_info().get("nomic-bert.context_length") instanceof Number context)
                    || context.intValue() <= 0) throw new EmbeddingFailure("Incompatible local embedding model.");
            return new Profile("ollama:" + LOCAL + ":" + tag.digest() + ":768:doc-v1", context.intValue());
        }
        verifyFreeProject();
        var info = client.get().uri(GOOGLE + model).header("x-goog-api-key", key).retrieve().body(GoogleInfo.class);
        if (info == null || !("models/" + model).equals(info.name()) || info.inputTokenLimit() <= 0
                || info.version() == null || !info.version().matches("[A-Za-z0-9._-]{1,80}")
                || info.supportedGenerationMethods() == null || !info.supportedGenerationMethods().contains("embedContent"))
            throw new EmbeddingFailure("Gemini embedding model unavailable or incompatible.");
        int limit = "gemini-embedding-2".equals(model) ? 8192 : 2048;
        return new Profile("gemini:" + model + ":" + info.version() + ":768:doc-v1", Math.min(info.inputTokenLimit(), limit));
    }

    public void validate(String text, int tokens, Profile profile) {
        // CL100K counts are only a preflight estimate for other tokenizers.
        if (tokens > profile.limit() || ("gemini".equals(provider)
                && text.getBytes(StandardCharsets.UTF_8).length > profile.limit()))
            throw new EmbeddingFailure("Chunk exceeds the provider input budget. Reduce INDEXING_CHUNK_SIZE.");
    }

    @Override public int dimensions() { return DIMENSIONS; }
    @Override public float[] embed(Document document) { return embed(document.getText()); }

    @Override
    public EmbeddingResponse call(EmbeddingRequest request) {
        return encode(request.getInstructions(), false);
    }

    public float[] embedQuestion(String question, Profile profile) {
        String query = "gemini".equals(provider) && "gemini-embedding-2".equals(model)
                ? "task: code retrieval | query: " + question : question;
        validate(query, CodeChunkingService.countTokens(query), profile);
        return encode(List.of(query), true).getResult().getOutput();
    }

    private EmbeddingResponse encode(List<String> inputs, boolean question) {
        requireConfigured();
        List<float[]> vectors;
        if ("ollama".equals(provider)) {
            String prefix = question ? "search_query: " : "search_document: ";
            var texts = inputs.stream().map(s -> prefix + s).toList();
            var response = client.post().uri(OLLAMA + port + "/api/embed")
                    .body(Map.of("model", LOCAL, "input", texts, "truncate", false))
                    .retrieve().body(LocalResult.class);
            if (response == null || !LOCAL.equals(response.model())) throw new EmbeddingFailure("Wrong local model.");
            vectors = response.embeddings();
        } else {
            verifyFreeProject();
            var requests = inputs.stream().map(text -> {
                var item = new java.util.HashMap<String, Object>();
                item.put("model", "models/" + model);
                item.put("outputDimensionality", DIMENSIONS);
                item.put("content", Map.of("parts", List.of(Map.of("text", text))));
                if (question && "gemini-embedding-001".equals(model)) item.put("taskType", "CODE_RETRIEVAL_QUERY");
                return item;
            }).toList();
            var response = client.post().uri(GOOGLE + model + ":batchEmbedContents").header("x-goog-api-key", key)
                    .body(Map.of("requests", requests)).retrieve().body(GoogleResult.class);
            if (response == null || response.embeddings() == null) throw new EmbeddingFailure("Missing Gemini vectors.");
            vectors = response.embeddings().stream().map(GoogleVector::values).toList();
        }
        if (vectors == null || vectors.size() != inputs.size()) throw new EmbeddingFailure("Incomplete embedding batch.");
        return new EmbeddingResponse(IntStream.range(0, vectors.size())
                .mapToObj(i -> new Embedding(vectors.get(i), i)).toList());
    }
}
