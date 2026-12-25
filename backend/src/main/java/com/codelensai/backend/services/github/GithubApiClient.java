package com.codelensai.backend.services.github;


import java.net.http.HttpClient;
import java.time.Duration;
import java.util.function.Supplier;
import java.util.regex.Pattern;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.web.client.RestClientException;
import org.springframework.web.client.RestClientResponseException;
import org.springframework.web.client.ResourceAccessException;
import com.codelensai.backend.exceptions.GithubException;
import com.codelensai.backend.exceptions.NotFoundException;

import java.util.ArrayList;
import java.util.Base64;
import java.util.List;
import java.util.Map;

import org.springframework.core.ParameterizedTypeReference;
import org.springframework.http.HttpHeaders;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestClient;

@Service
public class GithubApiClient {

    private static final String API_BASE = "https://api.github.com";

    private static final ParameterizedTypeReference<List<Map<String, Object>>> LIST_MAP = new ParameterizedTypeReference<>() {
    };
    private static final ParameterizedTypeReference<Map<String, Object>> MAP = new ParameterizedTypeReference<>() {
    };

    private static final Pattern NEXT = Pattern.compile("<[^>]+>;\\s*rel=\"next\"");
    private final RestClient http;

    @Autowired
    public GithubApiClient(@Value("${app.github.connect-timeout-ms:5000}") int connectMs,
            @Value("${app.github.read-timeout-ms:15000}") int readMs) {
        this(builder(connectMs, readMs));
    }

    private static RestClient.Builder builder(int connectMs, int readMs) {
        var client = HttpClient.newBuilder().connectTimeout(Duration.ofMillis(connectMs))
                .followRedirects(HttpClient.Redirect.NEVER).build();
        var factory = new JdkClientHttpRequestFactory(client);
        factory.setReadTimeout(Duration.ofMillis(readMs));
        return RestClient.builder().requestFactory(factory);
    }

    GithubApiClient(RestClient.Builder builder) {
        http = builder.baseUrl(API_BASE)
                .defaultHeader(HttpHeaders.ACCEPT, "application/vnd.github+json")
                .defaultHeader("X-GitHub-Api-Version", "2022-11-28")
                .defaultHeader(HttpHeaders.USER_AGENT, "CodeLensAI")
                .build();
    }

    public Map<String, Object> getProfile(String token, String owner) {
        return fetch(() -> client(token).get().uri("/users/{owner}", owner).retrieve().body(MAP));
    }

    public Map<String, Object> getRepository(String token, String owner, String name) {
        return fetch(() -> client(token).get().uri("/repos/{owner}/{name}", owner, name).retrieve().body(MAP));
    }

    public Map<String, Object> getRepositoryById(String token, long githubId) {
        return fetch(() -> client(token).get().uri("/repositories/{id}", githubId).retrieve().body(MAP));
    }

    public List<Map<String, Object>> listPublicRepos(String token, String owner, boolean organization) {
        String path = (organization ? "/orgs/" : "/users/") + "{owner}/repos?type="
                + (organization ? "public" : "owner") + "&per_page=100&page={page}";
        var all = new ArrayList<Map<String, Object>>();
        var api = client(token);
        for (int page = 1; ; page++) {
            int current = page;
            var response = fetch(() -> api.get().uri(path, owner, current).retrieve().toEntity(LIST_MAP));
            var rows = response.getBody();
            if (rows == null || rows.contains(null)) throw GithubException.upstream();
            all.addAll(rows);
            // Only use the relation as a signal. Never send credentials to a Link URL.
            String link = response.getHeaders().getFirst(HttpHeaders.LINK);
            if (link == null || !NEXT.matcher(link).find()) return all;
            if (rows.isEmpty()) throw GithubException.upstream();
        }
    }

    private static <T> T fetch(Supplier<T> request) {
        try {
            T result = request.get();
            if (result == null) throw GithubException.upstream();
            return result;
        } catch (RestClientResponseException e) {
            int status = e.getStatusCode().value();
            var headers = e.getResponseHeaders();
            if (status == 429 || (status == 403 && ((headers != null &&
                    ("0".equals(headers.getFirst("X-RateLimit-Remaining")) || headers.containsHeader("Retry-After")))
                    || e.getResponseBodyAsString().toLowerCase(java.util.Locale.ROOT).contains("rate limit")))) {
                throw new GithubException(HttpStatus.TOO_MANY_REQUESTS, "GitHub rate limit reached. Try again later.");
            }
            if (status == 403 || status == 404 || status == 451) {
                throw new NotFoundException("Public GitHub profile or repository not found.");
            }
            if (status == 401) {
                throw new GithubException(HttpStatus.BAD_GATEWAY, "GitHub authorization expired. Sign in again.");
            }
            throw GithubException.upstream();
        } catch (ResourceAccessException e) {
            throw new GithubException(HttpStatus.SERVICE_UNAVAILABLE, "Cannot reach GitHub. Try again later.");
        } catch (RestClientException e) {
            throw GithubException.upstream();
        }
    }

    public List<Map<String, Object>> listUserRepos(String accessToken) {
        List<Map<String, Object>> all = new ArrayList<>();
        int page = 1;
        while (page <= 10) {
            final int currentPage = page;
            List<Map<String, Object>> pageRepos = client(accessToken)
                    .get()
                    .uri(uriBuilder -> uriBuilder
                            .path("/user/repos")
                            .queryParam("affiliation", "owner,collaborator,organization_member")
                            .queryParam("sort", "updated")
                            .queryParam("per_page", 100)
                            .queryParam("page", currentPage)
                            .build())
                    .retrieve()
                    .body(LIST_MAP);
            if (pageRepos == null || pageRepos.isEmpty()) {
                break;
            }
            all.addAll(pageRepos);
            if (pageRepos.size() < 100) {
                break;
            }
            page++;
        }
        return all;
    }

    public record Commit(String sha, String treeSha) {}
    public record TreeEntry(String path, String mode, String type, String sha, Long size) {}
    public record Tree(boolean truncated, List<TreeEntry> tree) {}
    private record Blob(String encoding, String content, String sha) {}

    public Commit resolveCommit(String token, long id, String branch) {
        var commits = fetch(() -> client(token).get()
                .uri("/repositories/{id}/commits?sha={branch}&per_page=1", id, branch)
                .retrieve().body(LIST_MAP));
        if (commits.isEmpty() || !(commits.getFirst().get("commit") instanceof Map<?, ?> commit)
                || !(commit.get("tree") instanceof Map<?, ?> tree)) throw GithubException.upstream();
        return new Commit(sha(commits.getFirst().get("sha")), sha(tree.get("sha")));
    }

    public Tree getRepoTree(String token, long id, String treeSha, boolean recursive) {
        String path = "/repositories/{id}/git/trees/{sha}" + (recursive ? "?recursive=1" : "");
        Tree result = fetch(() -> client(token).get().uri(path, id, sha(treeSha)).retrieve().body(Tree.class));
        if (result.tree() == null) throw GithubException.upstream();
        return result;
    }

    public byte[] getFileContent(String token, long id, String blobSha, long size) {
        Blob blob = fetch(() -> client(token).get()
                .uri("/repositories/{id}/git/blobs/{sha}", id, sha(blobSha)).retrieve().body(Blob.class));
        if (!"base64".equals(blob.encoding()) || !blobSha.equals(blob.sha()) || blob.content() == null
                || blob.content().length() > size * 2 + 8) throw GithubException.upstream();
        try {
            byte[] bytes = Base64.getDecoder().decode(blob.content().replace("\n", "").replace("\r", ""));
            if (bytes.length != size) throw GithubException.upstream();
            return bytes;
        } catch (IllegalArgumentException ex) {
            throw GithubException.upstream();
        }
    }

    private static String sha(Object value) {
        if (value instanceof String hash && hash.matches("[a-f0-9]{40}")) return hash;
        throw GithubException.upstream();
    }

    private RestClient client(String accessToken) {
        if (accessToken == null || accessToken.isBlank()) return http;
        return http.mutate().defaultHeader(HttpHeaders.AUTHORIZATION, "Bearer " + accessToken).build();
    }
}
