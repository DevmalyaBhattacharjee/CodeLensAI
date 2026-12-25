package com.codelensai.backend.dto;

// Explicit public fields only. Never serialize a provider client or its configuration.
public record ProviderStatus(String provider, String model, boolean configured) {
    public static ProviderStatus inactive(String provider) {
        return new ProviderStatus("disabled".equals(provider) ? "disabled" : "unsupported", null, false);
    }
}
