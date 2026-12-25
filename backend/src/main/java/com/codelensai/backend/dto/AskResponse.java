package com.codelensai.backend.dto;

import java.util.List;

public record AskResponse(String answer, List<Citation> citations) {
    public record Citation(String filePath, int startLine, int endLine, String commitSha, String githubUrl) {}

    public static AskResponse insufficient() {
        return new AskResponse("I couldn't find enough supporting evidence in this repository.", List.of());
    }
}
