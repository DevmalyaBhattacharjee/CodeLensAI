package com.codelensai.backend.exceptions;

import org.springframework.http.HttpStatus;

public class GithubException extends RuntimeException {
    private final HttpStatus status;

    public GithubException(HttpStatus status, String message) {
        super(message);
        this.status = status;
    }

    public HttpStatus status() {
        return status;
    }

    public static GithubException upstream() {
        return new GithubException(HttpStatus.BAD_GATEWAY, "GitHub returned an unexpected response.");
    }
}
