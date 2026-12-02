package com.example.aichat.common.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/**
 * Incoming chat request.
 *
 * @param provider       logical provider id (qwen / deepseek / zhipu / moonshot / openai / ollama).
 *                       Null or blank means "use the server default provider".
 * @param model          optional per-request model override, e.g. "qwen-max".
 * @param message        the user's message. Bounded so a single request cannot exhaust context.
 * @param conversationId client-side conversation id; null starts a new conversation.
 * @param systemPrompt   optional per-request system prompt.
 */
public record ChatRequest(
        String provider,
        String model,
        @NotBlank(message = "message must not be blank")
        @Size(max = 8000, message = "message must not exceed 8000 characters") String message,
        String conversationId,
        @Size(max = 2000, message = "systemPrompt must not exceed 2000 characters") String systemPrompt
) {
    public String effectiveProvider(String defaultProvider) {
        return (provider == null || provider.isBlank()) ? defaultProvider : provider.trim();
    }
}
