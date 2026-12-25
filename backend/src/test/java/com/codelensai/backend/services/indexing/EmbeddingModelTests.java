package com.codelensai.backend.services.indexing;

import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.*;
import static org.springframework.test.web.client.response.MockRestResponseCreators.*;

import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.RestClient;

class EmbeddingModelTests {
    private final RestClient.Builder builder = RestClient.builder();
    private final MockRestServiceServer server = MockRestServiceServer.bindTo(builder).build();
    private final RestClient client = builder.build();
    private static final String VECTOR = "[1" + ",0".repeat(767) + "]";
    private static final String GEMINI = "https://generativelanguage.googleapis.com/v1beta/models/gemini-embedding-2";

    private SourceEmbeddingModel gemini() {
        return new SourceEmbeddingModel(client, "gemini", "gemini-embedding-2", "test-key", "123", "abc", "test-auth", 11434);
    }

    private void billing(boolean paid) {
        server.expect(requestTo("https://cloudbilling.googleapis.com/v1/projects/123/billingInfo"))
                .andExpect(header("Authorization", "Bearer test-auth"))
                .andRespond(withSuccess("{\"billingEnabled\":" + paid + "}", MediaType.APPLICATION_JSON));
        if (!paid) server.expect(requestTo("https://apikeys.googleapis.com/v2/projects/123/locations/global/keys/abc/keyString"))
                .andRespond(withSuccess("{\"keyString\":\"test-key\"}", MediaType.APPLICATION_JSON));
    }

    @Test
    void disabledOrMissingConfigurationMakesNoRequests() {
        for (String provider : List.of("disabled", "gemini", "unknown")) {
            var model = new SourceEmbeddingModel(client, provider, "gemini-embedding-2", "", "", "", "", 11434);
            assertNotNull(model.configurationError());
            assertThrows(EmbeddingFailure.class, model::inspect);
        }
        server.verify();
    }

    @Test
    void rejectsPaidProject() {
        billing(true);
        assertThrows(EmbeddingFailure.class, () -> gemini().embed(List.of("public")));
        server.verify();
    }

    @Test
    void verifiedFreeGemini() {
        billing(false);
        server.expect(requestTo(GEMINI)).andExpect(header("x-goog-api-key", "test-key"))
                .andRespond(withSuccess("""
                    {"name":"models/gemini-embedding-2","version":"002","inputTokenLimit":8192,
                     "supportedGenerationMethods":["embedContent"]}
                    """, MediaType.APPLICATION_JSON));
        billing(false);
        server.expect(requestTo(GEMINI + ":batchEmbedContents"))
                .andExpect(jsonPath("$.requests[0].outputDimensionality").value(768))
                .andExpect(jsonPath("$.requests[0].content.parts[0].text").value("public"))
                .andRespond(withSuccess("{\"embeddings\":[{\"values\":" + VECTOR + "}]}", MediaType.APPLICATION_JSON));
        var model = gemini();
        var profile = model.inspect();
        assertEquals(8192, profile.limit());
        assertThrows(EmbeddingFailure.class, () -> model.validate("x".repeat(8193), 600, profile));
        assertEquals(768, model.embed(List.of("public")).getFirst().length);
        server.verify();
    }

    @Test
    void localNomicMetadataAndBatch() {
        var model = new SourceEmbeddingModel(client, "ollama", "", "", "", "", "", 11434);
        server.expect(requestTo("http://127.0.0.1:11434/api/tags"))
                .andRespond(withSuccess("{\"models\":[{\"name\":\"nomic-embed-text:latest\",\"digest\":\""
                        + "a".repeat(64) + "\"}]}", MediaType.APPLICATION_JSON));
        server.expect(requestTo("http://127.0.0.1:11434/api/show"))
                .andRespond(withSuccess("""
                    {"capabilities":["embedding"],"model_info":{"nomic-bert.embedding_length":768,"nomic-bert.context_length":2048}}
                    """, MediaType.APPLICATION_JSON));
        server.expect(requestTo("http://127.0.0.1:11434/api/embed"))
                .andExpect(jsonPath("$.truncate").value(false))
                .andExpect(jsonPath("$.input[0]").value("search_document: hello"))
                .andRespond(withSuccess("{\"model\":\"nomic-embed-text:latest\",\"embeddings\":["
                        + VECTOR + "," + VECTOR + "]}", MediaType.APPLICATION_JSON));
        var profile = model.inspect();
        assertThrows(EmbeddingFailure.class, () -> model.validate("x", 2049, profile));
        assertEquals(2, model.embed(List.of("hello", "world")).size());
        server.verify();
    }

    @Test
    void bounded429AndRetryAfter() {
        var service = new EmbeddingService(gemini(), null, null, null, 2, 1);
        var calls = new AtomicInteger();
        var headers = new HttpHeaders();
        headers.add("Retry-After","0");
        assertThrows(EmbeddingFailure.class, () -> service.retry(() -> {
            calls.incrementAndGet();
            throw HttpClientErrorException.create(HttpStatus.TOO_MANY_REQUESTS, "limit", headers, null, null);
        }));
        assertEquals(2, calls.get());
        headers.set("Retry-After","120");
        assertThrows(EmbeddingFailure.class, () -> service.retry(() -> {
            calls.incrementAndGet();
            throw HttpClientErrorException.create(HttpStatus.TOO_MANY_REQUESTS, "limit", headers, null, null);
        }));
        assertEquals(3, calls.get());
    }

    @Test
    void rejectInvalidDimensionsAndValues() {
        for (float[] vector : List.of(new float[767], new float[768], new float[769]))
            assertThrows(EmbeddingFailure.class, () -> EmbeddingService.validateVectors(List.of(vector), 1));
        float[] bad = new float[768];
        bad[1] = Float.NaN;
        assertThrows(EmbeddingFailure.class, () -> EmbeddingService.validateVectors(List.of(bad), 1));
    }
}
