package com.example.aichat.service.core;

import com.example.aichat.common.dto.ChatRequest;
import com.example.aichat.common.dto.ChatResponse;
import com.example.aichat.common.dto.StreamChunk;
import com.example.aichat.service.config.AiChatProperties;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.ai.chat.messages.Message;
import org.springframework.ai.chat.messages.UserMessage;
import org.springframework.ai.openai.OpenAiChatOptions;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;
import reactor.core.publisher.Flux;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.TimeUnit;

/**
 * Application layer: thin controller, all business decisions live here.
 *
 * <p>Both blocking and streaming paths share the same prompt assembly, per-request
 * option resolution, timeout and error policy, so behaviour cannot drift between
 * the two endpoints.</p>
 */
@Service
public class ChatService {

    private static final Logger log = LoggerFactory.getLogger(ChatService.class);

    private final ModelRegistry registry;
    private final ConversationStore conversations;
    private final AiChatProperties properties;

    public ChatService(ModelRegistry registry, ConversationStore conversations, AiChatProperties properties) {
        this.registry = registry;
        this.conversations = conversations;
        this.properties = properties;
    }

    /** Blocking call, used by POST /api/chat. */
    public ChatResponse chat(ChatRequest request) {
        ModelRegistry.ProviderRuntime runtime = resolve(request);
        String conversationId = conversations.resolve(request.conversationId());
        String model = resolveModel(runtime, request);
        List<Message> messages = buildPrompt(conversationId, request);

        long start = System.nanoTime();
        org.springframework.ai.chat.model.ChatResponse upstream;
        try {
            upstream = runtime.chatClient().prompt()
                    .messages(messages)
                    .options(requestOptions(runtime, request))
                    .call()
                    .chatResponse();
        } catch (RuntimeException ex) {
            log.warn("Blocking model call failed for provider={} model={}: {}", runtime.id(), model, ex.toString());
            throw new ModelCallException(runtime.id(), ex);
        }

        String content = extractContent(upstream);
        conversations.appendTurn(conversationId, request.message(), content);
        long elapsedMs = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - start);
        log.info("chat done provider={} model={} elapsedMs={} tokens={}",
                runtime.id(), model, elapsedMs, extractTotalTokens(upstream));
        return new ChatResponse(runtime.id(), model, conversationId, content,
                elapsedMs, extractTotalTokens(upstream));
    }

    /** Streaming call, used by POST /api/chat/stream (text/event-stream). */
    public Flux<StreamChunk> stream(ChatRequest request) {
        ModelRegistry.ProviderRuntime runtime = resolve(request);
        String conversationId = conversations.resolve(request.conversationId());
        String model = resolveModel(runtime, request);

        if (!runtime.config().isStreaming()) {
            return Flux.just(StreamChunk.failure("Provider " + runtime.id() + " has streaming disabled"));
        }

        List<Message> messages = buildPrompt(conversationId, request);
        StringBuilder answer = new StringBuilder();

        return runtime.chatClient().prompt()
                .messages(messages)
                .options(requestOptions(runtime, request))
                .stream()
                .content()
                .map(delta -> {
                    if (delta != null) {
                        answer.append(delta);
                    }
                    return StreamChunk.delta(delta == null ? "" : delta);
                })
                // Only persist the turn after the whole stream succeeded.
                .concatWith(Flux.defer(() -> {
                    conversations.appendTurn(conversationId, request.message(), answer.toString());
                    log.info("stream done provider={} model={} chars={}", runtime.id(), model, answer.length());
                    return Flux.just(StreamChunk.finish(runtime.id(), model, conversationId));
                }))
                .timeout(properties.getRequestTimeout())
                .onErrorResume(ex -> {
                    log.warn("Streaming model call failed provider={} model={}: {}", runtime.id(), model, ex.toString());
                    return Flux.just(StreamChunk.failure(safeError(ex)));
                });
    }

    private ModelRegistry.ProviderRuntime resolve(ChatRequest request) {
        return registry.require(request.effectiveProvider(properties.getDefaultProvider()));
    }

    /**
     * The history contains only COMPLETED turns. The current user message must be
     * appended explicitly, otherwise the model is called with a system prompt and past
     * answers but never sees what was just asked.
     */
    private List<Message> buildPrompt(String conversationId, ChatRequest request) {
        List<Message> messages = new ArrayList<>(
                conversations.snapshot(conversationId, request.systemPrompt()));
        messages.add(new UserMessage(request.message()));
        return List.copyOf(messages);
    }

    private static String resolveModel(ModelRegistry.ProviderRuntime runtime, ChatRequest request) {
        return StringUtils.hasText(request.model())
                ? request.model().trim()
                : runtime.config().getModel();
    }

    /** Always pass a complete options object; do not depend on provider-side merging. */
    private static OpenAiChatOptions requestOptions(ModelRegistry.ProviderRuntime runtime, ChatRequest request) {
        AiChatProperties.Provider config = runtime.config();
        OpenAiChatOptions.Builder builder = OpenAiChatOptions.builder().model(resolveModel(runtime, request));
        if (config.getTemperature() != null) {
            builder.temperature(config.getTemperature());
        }
        if (config.getMaxTokens() != null) {
            builder.maxTokens(config.getMaxTokens());
        }
        return builder.build();
    }

    private static String extractContent(org.springframework.ai.chat.model.ChatResponse response) {
        if (response == null || response.getResult() == null || response.getResult().getOutput() == null) {
            return "";
        }
        String text = response.getResult().getOutput().getText();
        return text == null ? "" : text;
    }

    private static Integer extractTotalTokens(org.springframework.ai.chat.model.ChatResponse response) {
        if (response == null || response.getMetadata() == null || response.getMetadata().getUsage() == null) {
            return null;
        }
        return response.getMetadata().getUsage().getTotalTokens();
    }

    /** Never echo raw upstream text (may contain URLs or provider internals) to the browser. */
    private static String safeError(Throwable ex) {
        return "上游模型调用失败（" + ex.getClass().getSimpleName() + "），请稍后重试或切换模型";
    }
}
