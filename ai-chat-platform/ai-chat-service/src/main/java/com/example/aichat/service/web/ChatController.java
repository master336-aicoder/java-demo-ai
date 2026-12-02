package com.example.aichat.service.web;

import com.example.aichat.common.api.ApiResponse;
import com.example.aichat.common.dto.ChatRequest;
import com.example.aichat.common.dto.ChatResponse;
import com.example.aichat.common.dto.ModelDescriptor;
import com.example.aichat.common.dto.StreamChunk;
import com.example.aichat.service.core.ChatService;
import com.example.aichat.service.core.ConversationStore;
import com.example.aichat.service.core.ModelRegistry;
import jakarta.validation.Valid;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import reactor.core.publisher.Flux;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Thin HTTP adapter. No model logic here. */
@RestController
@RequestMapping("/api")
public class ChatController {

    private final ChatService chatService;
    private final ModelRegistry registry;
    private final ConversationStore conversations;

    public ChatController(ChatService chatService, ModelRegistry registry, ConversationStore conversations) {
        this.chatService = chatService;
        this.registry = registry;
        this.conversations = conversations;
    }

    /** Blocking JSON call. */
    @PostMapping("/chat")
    public ApiResponse<ChatResponse> chat(@Valid @RequestBody ChatRequest request) {
        return ApiResponse.ok(chatService.chat(request));
    }

    /**
     * SSE streaming. Spring MVC serializes each {@link StreamChunk} as one
     * {@code data: {...}} event — no manual SseEmitter/thread plumbing required.
     */
    @PostMapping(value = "/chat/stream", produces = MediaType.TEXT_EVENT_STREAM_VALUE)
    public Flux<StreamChunk> stream(@Valid @RequestBody ChatRequest request) {
        return chatService.stream(request);
    }

    /** Provider catalogue, safe to expose: no API keys. */
    @GetMapping("/models")
    public ApiResponse<List<ModelDescriptor>> models() {
        return ApiResponse.ok(registry.descriptors());
    }

    @GetMapping("/health")
    public ApiResponse<Map<String, Object>> health() {
        Map<String, Object> data = new LinkedHashMap<>();
        data.put("status", registry.availableIds().isEmpty() ? "DEGRADED" : "UP");
        data.put("defaultProvider", registry.properties().getDefaultProvider());
        data.put("availableProviders", List.copyOf(registry.availableIds()));
        data.put("activeConversations", conversations.size());
        return ApiResponse.ok(data);
    }

    @DeleteMapping("/conversations/{id}")
    public ApiResponse<Void> clearConversation(@PathVariable String id) {
        conversations.clear(id);
        return ApiResponse.ok(null);
    }
}
