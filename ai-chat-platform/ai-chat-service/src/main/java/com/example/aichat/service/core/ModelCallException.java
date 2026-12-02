package com.example.aichat.service.core;

/** Wraps upstream LLM failures so the web layer never leaks raw SDK exceptions. */
public class ModelCallException extends RuntimeException {

    private final String provider;

    public ModelCallException(String provider, Throwable cause) {
        super("Model call failed for provider: " + provider, cause);
        this.provider = provider;
    }

    public String getProvider() {
        return provider;
    }
}
