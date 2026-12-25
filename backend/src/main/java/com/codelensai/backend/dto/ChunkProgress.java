package com.codelensai.backend.dto;

public record ChunkProgress(int filesProcessed, int filesTotal, int chunksCreated) {}
