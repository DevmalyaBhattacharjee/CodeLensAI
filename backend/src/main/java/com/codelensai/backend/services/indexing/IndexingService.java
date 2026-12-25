package com.codelensai.backend.services.indexing;

import com.codelensai.backend.dto.IndexStatusResponse;
import com.codelensai.backend.entity.IndexStatus;
import com.codelensai.backend.services.RepositoryImportService;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.core.task.TaskRejectedException;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;

@Service
@RequiredArgsConstructor
public class IndexingService {
    private final RepositoryImportService imports;
    private final IndexJobs jobs;
    private final IndexWorker worker;

    public IndexStatusResponse startIndexing(UUID repoId, UUID userId) {
        // Only a personal public import can reach the worker. No synchronized/private fallback.
        // Avoid waiting on a publication transaction and accidentally starting another job afterwards.
        // The locked reserve operation still handles simultaneous submissions.
        imports.find(userId, repoId).ifPresent(r -> {
            if (r.indexStatus() == IndexStatus.PENDING || r.indexStatus() == IndexStatus.INDEXING) {
                throw new ResponseStatusException(HttpStatus.CONFLICT, "This repository is already being processed.");
            }
        });
        imports.refresh(userId, repoId);
        var job = jobs.reserve(repoId, userId);
        try {
            worker.indexAsync(job);
        } catch (TaskRejectedException ex) {
            jobs.fail(job, "Indexing queue full. Please retry later.");
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "Indexing queue full. Please retry later.");
        }
        return job.status();
    }
}
