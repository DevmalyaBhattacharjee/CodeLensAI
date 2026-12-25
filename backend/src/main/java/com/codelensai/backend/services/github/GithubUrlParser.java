package com.codelensai.backend.services.github;

import java.util.regex.Pattern;
import com.codelensai.backend.exceptions.BadRequestException;

public final class GithubUrlParser {
    public enum Type { PROFILE, REPOSITORY }
    public record Target(Type type, String owner, String repository) {}

    private static final Pattern INPUT = Pattern.compile(
            "(?i)(?:https://github\\.com/)?([a-z0-9](?:[a-z0-9]|-(?=[a-z0-9])){0,38})"
            + "(?:/([a-z0-9_.-]{1,104}))?/?");

    private GithubUrlParser() {}

    public static Target parse(String input) {
        if (input == null || input.length() > 256) throw invalid();
        var match = INPUT.matcher(input.strip());
        if (!match.matches()) throw invalid();
        String owner = match.group(1);
        String name = match.group(2);
        if (name == null) return new Target(Type.PROFILE, owner, null);
        name = name.replaceFirst("(?i)\\.git$", "");
        if (name.length() > 100 || name.matches("\\.*")) throw invalid();
        return new Target(Type.REPOSITORY, owner, name);
    }

    private static BadRequestException invalid() {
        return new BadRequestException("Enter a GitHub username, owner/repository or HTTPS GitHub URL.");
    }
}
