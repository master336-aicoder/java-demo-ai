package com.example.aichat.service.config;

import com.example.aichat.service.core.ModelRegistry;
import com.example.aichat.service.core.UnknownProviderException;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;

import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

class MultiModelConfigTest {

    private final MultiModelConfig config = new MultiModelConfig();

    private static AiChatProperties props(String apiKey, boolean enabled) {
        AiChatProperties props = new AiChatProperties();
        AiChatProperties.Provider provider = new AiChatProperties.Provider();
        provider.setBaseUrl("http://127.0.0.1:9/v1");
        provider.setApiKey(apiKey);
        provider.setModel("test-model");
        provider.setEnabled(enabled);
        provider.setStreaming(true);
        props.getProviders().put("qwen", provider);
        return props;
    }

    @Test
    void providerWithoutCredentialsIsSkippedButStillListed() {
        ModelRegistry registry = config.modelRegistry(props("", true));
        assertTrue(registry.availableIds().isEmpty());
        assertEquals(1, registry.descriptors().size());
        assertFalse(registry.descriptors().get(0).enabled());
        assertThrows(UnknownProviderException.class, () -> registry.require("qwen"));
    }

    @Test
    void disabledProviderIsSkipped() {
        ModelRegistry registry = config.modelRegistry(props("a-key", false));
        assertTrue(registry.availableIds().isEmpty());
    }

    @Test
    void configuredProviderIsRegisteredWithoutAnyNetworkCall() {
        ModelRegistry registry = config.modelRegistry(props("a-key", true));
        assertEquals(Set.of("qwen"), registry.availableIds());
        assertTrue(registry.descriptors().get(0).enabled());
        assertNotNull(registry.require("qwen").chatClient());
    }

    @Test
    void publicDescriptorsNeverContainTheApiKey() throws Exception {
        ModelRegistry registry = config.modelRegistry(props("super-secret-value", true));
        String json = new ObjectMapper().writeValueAsString(registry.descriptors());
        assertFalse(json.contains("super-secret-value"));
        assertTrue(json.contains("qwen"));
    }
}
