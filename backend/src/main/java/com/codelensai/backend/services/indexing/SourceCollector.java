package com.codelensai.backend.services.indexing;

import com.codelensai.backend.exceptions.GithubException;
import com.codelensai.backend.services.github.GithubApiClient;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.List;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

@Component
class SourceCollector {
    record File(String path, String sha, long size) {}
    private record Directory(String prefix, String sha) {}

    private final GithubApiClient github;
    private final int maxFiles;
    private final long maxFileBytes;
    private final long maxTotalBytes;
    private final long delay;

    SourceCollector(GithubApiClient github, @Value("${app.indexing.max-files:500}") int maxFiles,
            @Value("${app.indexing.max-file-bytes:102400}") long maxFileBytes,
            @Value("${app.indexing.max-total-bytes:10485760}") long maxTotalBytes,
            @Value("${app.github.api-delay-ms:50}") long delay) {
        if (maxFiles <= 0 || maxFileBytes <= 0 || maxTotalBytes <= 0 || delay < 0)
            throw new IllegalArgumentException("Invalid indexing limits");
        this.github = github;
        this.maxFiles = maxFiles;
        this.maxFileBytes = maxFileBytes;
        this.maxTotalBytes = maxTotalBytes;
        this.delay = delay;
    }

    void pause() throws InterruptedException {
        Thread.sleep(delay);
    }

    List<File> select(String token, long id, String root) throws InterruptedException {
        var recursive = github.getRepoTree(token, id, root, true);
        var directories = new ArrayDeque<Directory>();
        directories.add(new Directory("", root));
        var files = new ArrayList<File>();
        long remaining = maxTotalBytes;
        int requests = 0;
        while (!directories.isEmpty()) {
            var dir = directories.remove();
            var tree = recursive;
            if (recursive.truncated()) {
                // Discard partial recursive results. Walk complete subtrees from the same commit.
                if (++requests > 2000) throw GithubException.upstream();
                pause();
                tree = github.getRepoTree(token, id, dir.sha(), false);
                if (tree.truncated()) throw GithubException.upstream();
            }
            for (var item : tree.tree()) {
                String path = dir.prefix() + item.path();
                if ("tree".equals(item.type()) && recursive.truncated()
                        && "040000".equals(item.mode()) && SourceFilter.allowedPath(path, true)) {
                    directories.add(new Directory(path + "/", item.sha()));
                }
                if (!"blob".equals(item.type()) || !("100644".equals(item.mode()) || "100755".equals(item.mode()))
                        || item.size() == null || item.size() <= 0 || item.size() > maxFileBytes
                        || item.size() > remaining || !SourceFilter.allowedPath(path, false)) continue;
                files.add(new File(path, item.sha(), item.size()));
                remaining -= item.size();
                if (files.size() == maxFiles || remaining == 0) return files;
            }
        }
        return files;
    }
}
