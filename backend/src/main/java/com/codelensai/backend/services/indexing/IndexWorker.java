package com.codelensai.backend.services.indexing;

import com.codelensai.backend.exceptions.GithubException;
import com.codelensai.backend.exceptions.NotFoundException;
import com.codelensai.backend.services.RepositoryImportService;
import com.codelensai.backend.services.UserService;
import com.codelensai.backend.services.github.GithubApiClient;
import com.codelensai.backend.services.indexing.IndexJobs.Job;
import java.util.LinkedHashMap;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Service;

@Service
@Slf4j
@RequiredArgsConstructor
public class IndexWorker {
    private final IndexJobs jobs;
    private final RepositoryImportService imports;
    private final UserService users;
    private final GithubApiClient github;
    private final SourceCollector collector;

    @Async("indexingExecutor")
    public void indexAsync(Job job) {
        try {
            jobs.progress(job, null, 0, 0);
            var repo = imports.refresh(job.userId(), job.id());
            var token = users.decryptAccessToken(users.requiredById(job.userId()));
            var commit = github.resolveCommit(token, job.githubId(), repo.defaultBranch());
            jobs.progress(job, commit.sha(), 0, 0);
            var candidates = collector.select(token, job.githubId(), commit.treeSha());
            jobs.progress(job, commit.sha(), candidates.size(), 0);
            var sources = new LinkedHashMap<String, String>();
            int processed = 0;
            for (var file : candidates) {
                collector.pause();
                byte[] bytes = github.getFileContent(token, job.githubId(), file.sha(), file.size());
                String text = SourceFilter.safeText(bytes);
                if (text != null) sources.put(file.path(), text);
                jobs.progress(job, commit.sha(), candidates.size(), ++processed);
            }
            // GitHub access or the user's import may have changed while fetching the blobs.
            imports.refresh(job.userId(), job.id());
            if (sources.isEmpty()) {
                jobs.fail(job, "No eligible source files were found within the configured limits.");
                return;
            }
            jobs.finish(job, commit.sha(), sources);
            log.info("Prepared {} files for repository {}", sources.size(), job.id());
        } catch (EmbeddingService.VisibilityLost ex) {
            imports.revoke(job.id(), job.linkId());
        } catch (EmbeddingFailure ex) {
            jobs.fail(job, ex.getMessage());
        } catch (InterruptedException ex) {
            jobs.fail(job, "Source preparation interrupted. Please retry.");
            Thread.currentThread().interrupt();
        } catch (NotFoundException ex) {
            jobs.fail(job, "Repository, import or commit no longer available.");
        } catch (GithubException ex) {
            jobs.fail(job, ex.getMessage());
        } catch (RuntimeException ex) {
            log.warn("Source preparation failed for repository {} ({})", job.id(), ex.getClass().getSimpleName());
            jobs.fail(job, "Repository processing failed. Previous data was preserved. Please retry.");
        }
    }
}
