package com.example.aichat.common.dto;

/**
 * Result of a synchronous (non-streaming) chat call.
 */
public record ChatResponse(
        String provider,
        String model,
        String conversationId,
        String content,
        long elapsedMs,
        Integer totalTokens
) {
}
