package com.example.aichat.service.core;

import java.util.Set;

/** Raised when a request names a provider that is not configured / has no credentials. */
public class UnknownProviderException extends RuntimeException {

    private final transient Set<String> available;

    public UnknownProviderException(String provider, Set<String> available) {
        super("Unknown or unavailable model provider: " + provider);
        this.available = available;
    }

    public Set<String> getAvailable() {
        return available;
    }
}
