package com.example.aichat.common.dto;

/**
 * Public view of a configured model provider. Never contains the API key.
 */
public record ModelDescriptor(
        String provider,
        String model,
        String baseUrl,
        boolean streamingSupported,
        boolean enabled
) {
}
