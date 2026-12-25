package com.codelensai.backend.dto;

public record EmbeddingProgress(boolean active, int processed, int total, String model, String notice) {}
