package com.example.aichat.service.core;

import com.example.aichat.common.dto.ChatRequest;
import com.example.aichat.common.dto.ChatResponse;
import com.example.aichat.service.config.AiChatProperties;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.ai.chat.model.Generation;
import reactor.core.publisher.Flux;
import reactor.test.StepVerifier;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.Mockito.*;

/** Business-logic tests with a mocked ChatClient: no network, deterministic. */
class ChatServiceTest {

    private ChatClient client;
    private ChatClient.ChatClientRequestSpec requestSpec;
    private ChatClient.CallResponseSpec callSpec;
    private ChatClient.StreamResponseSpec streamSpec;
    private ChatService service;
    private ConversationStore store;

    @BeforeEach
    void setUp() {
        client = mock(ChatClient.class);
        requestSpec = mock(ChatClient.ChatClientRequestSpec.class);
        callSpec = mock(ChatClient.CallResponseSpec.class);
        streamSpec = mock(ChatClient.StreamResponseSpec.class);

        when(client.prompt()).thenReturn(requestSpec);
        when(requestSpec.messages(anyList())).thenReturn(requestSpec);
        when(requestSpec.options(any())).thenReturn(requestSpec);
        when(requestSpec.call()).thenReturn(callSpec);
        when(requestSpec.stream()).thenReturn(streamSpec);

        AiChatProperties props = new AiChatProperties();
        props.setDefaultProvider("qwen");
        props.setMaxHistoryMessages(4);
        store = new ConversationStore(props);

        AiChatProperties.Provider provider = new AiChatProperties.Provider();
        provider.setModel("test-model");
        provider.setBaseUrl("http://127.0.0.1:9/v1");
        provider.setApiKey("test-key");
        provider.setStreaming(true);

        ModelRegistry registry = mock(ModelRegistry.class);
        when(registry.require("qwen"))
                .thenReturn(new ModelRegistry.ProviderRuntime("qwen", provider, client));

        service = new ChatService(registry, store, props);
    }

    private static org.springframework.ai.chat.model.ChatResponse response(String text) {
        return new org.springframework.ai.chat.model.ChatResponse(
                List.of(new Generation(new AssistantMessage(text))));
    }

    @Test
    void blockingChatReturnsContentAndCreatesConversation() {
        when(callSpec.chatResponse()).thenReturn(response("你好呀"));

        ChatResponse result = service.chat(new ChatRequest("qwen", null, "你好", null, null));

        assertEquals("你好呀", result.content());
        assertEquals("qwen", result.provider());
        assertEquals("test-model", result.model());
        assertNotNull(result.conversationId());
        assertEquals(1, store.size());
    }

    @Test
    void secondTurnCarriesPriorHistoryInThePrompt() {
        when(callSpec.chatResponse()).thenReturn(response("ok"));
        String conversationId = service.chat(new ChatRequest("qwen", null, "第一句", null, null))
                .conversationId();

        service.chat(new ChatRequest("qwen", null, "第二句", conversationId, null));

        // 1 system + 2 (user+assistant) from turn 1 + 1 new user = 4 messages
        verify(requestSpec, times(2)).messages(anyList());
        verify(requestSpec).messages(argThat(
                (List<org.springframework.ai.chat.messages.Message> messages) -> messages.size() == 4));
    }

    @Test
    void perRequestModelOverrideIsApplied() {
        when(callSpec.chatResponse()).thenReturn(response("ok"));

        ChatResponse result = service.chat(new ChatRequest("qwen", "qwen-max", "hi", null, null));

        assertEquals("qwen-max", result.model());
        verify(requestSpec).options(argThat(options ->
                "qwen-max".equals(options.getModel())));
    }

    @Test
    void upstreamFailureIsWrappedNotSwallowed() {
        when(callSpec.chatResponse()).thenThrow(new IllegalStateException("upstream 500"));
        String conversationId = "fixed-conversation";

        assertThrows(ModelCallException.class,
                () -> service.chat(new ChatRequest("qwen", null, "hi", conversationId, null)));
        // The conversation object exists, but no failed turn may enter the history.
        assertEquals(1, store.snapshot(conversationId, null).size());
    }

    @Test
    void streamEmitsEveryDeltaThenTerminalEvent() {
        when(streamSpec.content()).thenReturn(Flux.just("你", "好", "呀"));

        StepVerifier.create(service.stream(new ChatRequest("qwen", null, "hi", null, null)))
                .expectNextMatches(c -> "你".equals(c.delta()) && !c.done())
                .expectNextMatches(c -> "好".equals(c.delta()) && !c.done())
                .expectNextMatches(c -> "呀".equals(c.delta()) && !c.done())
                .expectNextMatches(c -> c.done() && "qwen".equals(c.provider())
                        && c.error() == null && c.conversationId() != null)
                .verifyComplete();
    }

    @Test
    void streamFailureBecomesAnErrorChunkInsteadOfAnUnmappedException() {
        when(streamSpec.content()).thenReturn(Flux.error(new IllegalStateException("stream broke")));

        StepVerifier.create(service.stream(new ChatRequest("qwen", null, "hi", null, null)))
                .expectNextMatches(c -> c.done() && c.error() != null && !c.error().isBlank())
                .verifyComplete();
    }
}
