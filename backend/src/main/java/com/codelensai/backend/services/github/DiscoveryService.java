package com.codelensai.backend.services.github;

import java.time.Instant;
import java.time.format.DateTimeParseException;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import org.springframework.stereotype.Service;
import com.codelensai.backend.dto.DiscoveryResponse;
import com.codelensai.backend.dto.DiscoveryResponse.Profile;
import com.codelensai.backend.dto.DiscoveryResponse.PublicRepo;
import com.codelensai.backend.exceptions.GithubException;
import com.codelensai.backend.exceptions.NotFoundException;
import com.codelensai.backend.services.UserService;
import lombok.RequiredArgsConstructor;

@Service
@RequiredArgsConstructor
public class DiscoveryService {
    private final GithubApiClient github;
    private final UserService users;

    public DiscoveryResponse discover(UUID userId, String input) {
        var target = GithubUrlParser.parse(input);
        if (target.type() == GithubUrlParser.Type.REPOSITORY) {
            var repo = publicByName(userId, target.owner(), target.repository());
            return new DiscoveryResponse(target.type(), null, List.of(), repo);
        }
        String token = token(userId);
        var data = github.getProfile(token, target.owner());
        var profile = new Profile(number(data, "id"), required(data, "login"), text(data, "name"),
                text(data, "avatar_url"), required(data, "html_url"), required(data, "type"),
                text(data, "bio"), number(data, "public_repos"));
        boolean organization = "Organization".equals(profile.accountType());
        var repos = github.listPublicRepos(token, target.owner(), organization).stream()
                .filter(DiscoveryService::isPublic)
                .map(DiscoveryService::repository).toList();
        return new DiscoveryResponse(target.type(), profile, repos, null);
    }

    public PublicRepo publicByName(UUID userId, String owner, String name) {
        return requirePublic(github.getRepository(token(userId), owner, name));
    }

    public PublicRepo publicById(UUID userId, long githubId) {
        var result = requirePublic(github.getRepositoryById(token(userId), githubId));
        if (result.githubRepoId() != githubId) throw GithubException.upstream();
        return result;
    }

    private String token(UUID userId) {
        var user = users.requiredById(userId);
        return user.getAccessToken() == null ? null : users.decryptAccessToken(user);
    }

    private static PublicRepo requirePublic(Map<String, Object> repo) {
        if (!isPublic(repo)) throw new NotFoundException("Public repository not found.");
        return repository(repo);
    }

    private static boolean isPublic(Map<String, Object> data) {
        return Boolean.FALSE.equals(data.get("private")) && "public".equals(data.get("visibility"));
    }

    private static PublicRepo repository(Map<String, Object> data) {
        if (!(data.get("owner") instanceof Map<?, ?> owner)) throw GithubException.upstream();
        try {
            return new PublicRepo(number(data, "id"), required(data, "name"), required(data, "full_name"),
                    required(owner, "login"), text(owner, "avatar_url"), text(data, "description"),
                    required(data, "html_url"), required(data, "default_branch"), text(data, "language"),
                    number(data, "stargazers_count"), number(data, "forks_count"), number(data, "size"),
                    "public", Boolean.TRUE.equals(data.get("archived")), Instant.parse(required(data, "updated_at")));
        } catch (DateTimeParseException e) {
            throw GithubException.upstream();
        }
    }

    private static String text(Map<?, ?> data, String key) {
        return data.get(key) instanceof String value ? value : null;
    }

    private static String required(Map<?, ?> data, String key) {
        String value = text(data, key);
        if (value == null || value.isBlank()) throw GithubException.upstream();
        return value;
    }

    private static long number(Map<?, ?> data, String key) {
        if (data.get(key) instanceof Number value) return value.longValue();
        throw GithubException.upstream();
    }
}
