package com.codelensai.backend.services.indexing;

public final class EmbeddingFailure extends RuntimeException {
    EmbeddingFailure(String message) { super(message); }
}
