package com.example.aichat.common.dto;

/**
 * One SSE event payload. The browser parses these JSON objects from the text/event-stream.
 *
 * @param delta          incremental text, empty for the terminal event
 * @param done           true on the final event (success or error)
 * @param provider       resolved provider id
 * @param model          resolved model name
 * @param conversationId conversation id to reuse on the next turn
 * @param error          error message when the stream failed; null otherwise
 */
public record StreamChunk(
        String delta,
        boolean done,
        String provider,
        String model,
        String conversationId,
        String error
) {
    public static StreamChunk delta(String text) {
        return new StreamChunk(text, false, null, null, null, null);
    }

    public static StreamChunk finish(String provider, String model, String conversationId) {
        return new StreamChunk("", true, provider, model, conversationId, null);
    }

    public static StreamChunk failure(String message) {
        return new StreamChunk("", true, null, null, null, message);
    }
}
