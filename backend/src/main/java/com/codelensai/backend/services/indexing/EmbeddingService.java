package com.codelensai.backend.services.indexing;

import com.codelensai.backend.dto.EmbeddingProgress;
import com.codelensai.backend.exceptions.NotFoundException;
import com.codelensai.backend.repository.RepositoryImportRepository;
import com.codelensai.backend.services.github.DiscoveryService;
import com.codelensai.backend.services.indexing.EmbeddingStore.Input;
import com.codelensai.backend.services.indexing.IndexJobs.Job;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Supplier;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.web.client.*;

@Service
public class EmbeddingService {
    static final class VisibilityLost extends RuntimeException {}
    private final SourceEmbeddingModel model;
    private final EmbeddingStore store;
    private final DiscoveryService discovery;
    private final RepositoryImportRepository imports;
    private final int batchSize;
    private final int retries;
    private final Map<UUID, EmbeddingProgress> running = new ConcurrentHashMap<>();

    public EmbeddingService(SourceEmbeddingModel model, EmbeddingStore store, DiscoveryService discovery,
                            RepositoryImportRepository imports,
                            @Value("${app.embeddings.batch-size}") int batchSize,
                            @Value("${app.embeddings.retries}") int retries) {
        if (batchSize < 1 || batchSize > 64 || retries < 0 || retries > 4)
            throw new IllegalArgumentException("Embedding batch size must be 1-64 and retries 0-4");
        this.model = model;
        this.store = store;
        this.discovery = discovery;
        this.imports = imports;
        this.batchSize = batchSize;
        this.retries = retries;
    }

    public EmbeddingProgress status(UUID run, String publishedModel) {
        var active = run == null ? null : running.get(run);
        if (active != null) return active;
        return new EmbeddingProgress(false, 0, 0, publishedModel, model.configurationError());
    }

    private void checkPublic(Job job) {
        if (!imports.existsById(job.linkId())) throw new EmbeddingFailure("Import removed. Embedding cancelled.");
        try {
            discovery.publicById(job.userId(), job.githubId());
        } catch (NotFoundException denied) {
            throw new VisibilityLost();
        }
    }

    public String generate(Job job, String sha, int count, boolean previouslyPublished) {
        if (model.disabled() && !previouslyPublished) return null;
        if (model.configurationError() != null) throw new EmbeddingFailure(model.configurationError());
        if (count < 1) throw new EmbeddingFailure("No chunks available to embed.");
        long deadline = System.nanoTime() + Duration.ofMinutes(10).toNanos();
        running.put(job.run(), new EmbeddingProgress(true, 0, count, null, null));
        try {
            var profile = retry(model::inspect);
            String identity = profile.identity();
            var rows = store.inputs(job.id(), job.run(), sha, identity);
            if (rows.size() != count) throw new EmbeddingFailure("Chunk snapshot changed.");
            var distinct = new LinkedHashMap<String, Input>();
            for (Input row : rows) {
                if (!SourceFilter.allowedPath(row.path(), false)
                        || SourceFilter.safeText(row.text().getBytes(StandardCharsets.UTF_8)) == null)
                    throw new EmbeddingFailure("Potentially sensitive chunk detected. No text was submitted.");
                model.validate(row.text(), row.tokens(), profile);
                distinct.putIfAbsent(row.hash(), row);
            }
            store.ensureIndex(identity);
            var pending = distinct.values().stream().filter(row -> !row.cached()).toList();
            int total = distinct.size();
            int reused = total - pending.size();
            running.put(job.run(), new EmbeddingProgress(true, reused, total, identity, null));
            for (int from = 0; from < pending.size(); from += batchSize) {
                var batch = pending.subList(from, Math.min(from + batchSize, pending.size()));
                var texts = batch.stream().map(Input::text).toList();
                var vectors = retry(() -> {
                    if (System.nanoTime() >= deadline) throw new EmbeddingFailure("Embedding deadline exceeded.");
                    if (!profile.equals(model.inspect())) throw new EmbeddingFailure("Embedding model changed during indexing.");
                    checkPublic(job);
                    return model.embed(texts);
                });
                validateVectors(vectors, batch.size());
                store.save(job.id(), identity, batch, vectors);
                running.put(job.run(), new EmbeddingProgress(true, reused + from + batch.size(), total, identity, null));
            }
            if (!profile.equals(retry(model::inspect))) throw new EmbeddingFailure("Embedding model changed during indexing.");
            checkPublic(job);
            store.publish(job.id(), job.run(), sha, identity, count);
            return identity;
        } finally {
            running.remove(job.run());
        }
    }

    public static void validateVectors(List<float[]> vectors, int expected) {
        if (vectors == null || vectors.size() != expected) throw new EmbeddingFailure("Incomplete embedding batch.");
        for (float[] vector : vectors) {
            if (vector == null || vector.length != SourceEmbeddingModel.DIMENSIONS)
                throw new EmbeddingFailure("Expected 768-dimensional embeddings.");
            double norm = 0;
            for (float v : vector) norm += (double) v * v;
            if (!Double.isFinite(norm) || norm == 0) throw new EmbeddingFailure("Invalid or empty embedding vector.");
        }
    }

    <T> T retry(Supplier<T> request) {
        for (int attempt = 0; ; attempt++) {
            long delay = 500L << attempt;
            try {
                return request.get();
            } catch (RestClientResponseException e) {
                int status = e.getStatusCode().value();
                if (status != 429 && !e.getStatusCode().is5xxServerError())
                    throw new EmbeddingFailure("Embedding request rejected. Check model, permissions and input limits.");
                String header = e.getResponseHeaders() == null ? null : e.getResponseHeaders().getFirst("Retry-After");
                if (header != null) {
                    if (!header.matches("[0-9]{1,3}")) throw new EmbeddingFailure("Provider requested a delayed retry. Retry later.");
                    delay = Math.max(delay, Long.parseLong(header) * 1000L);
                }
                if (delay > 15000 || attempt >= retries) throw new EmbeddingFailure(status == 429
                        ? "Embedding rate limit reached. Retry later." : "Embedding provider temporarily unavailable.");
            } catch (ResourceAccessException e) {
                if (attempt >= retries) throw new EmbeddingFailure("Embedding provider unreachable. Check local service or network.");
            } catch (RestClientException e) {
                throw new EmbeddingFailure("Invalid embedding provider response.");
            }
            try {
                Thread.sleep(delay);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                throw new EmbeddingFailure("Embedding cancelled.");
            }
        }
    }
}
