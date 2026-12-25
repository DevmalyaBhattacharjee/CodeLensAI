package com.codelensai.backend.dto;

import java.time.Instant;
import java.util.List;
import com.codelensai.backend.services.github.GithubUrlParser.Type;

public record DiscoveryResponse(Type type, Profile profile, List<PublicRepo> repositories, PublicRepo repository) {
    public record Profile(long githubId, String username, String displayName, String avatarUrl,
            String profileUrl, String accountType, String bio, long publicRepoCount) {}

    public record PublicRepo(long githubRepoId, String name, String fullName, String owner,
            String ownerAvatarUrl, String description, String htmlUrl, String defaultBranch,
            String language, long stars, long forks, long size, String visibility,
            boolean archived, Instant updatedAt) {}
}
