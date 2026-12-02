package com.example.aichat.service.core;

import com.example.aichat.common.dto.ModelDescriptor;
import com.example.aichat.service.config.AiChatProperties;
import org.springframework.ai.chat.client.ChatClient;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Immutable registry holding one {@link ChatClient} per usable provider.
 *
 * <p>Providers that are disabled or have no API key are intentionally absent from
 * {@code runtimes}; they are still listed by {@link #descriptors()} so the UI can show
 * what is configured. This is what makes a single codebase work with any subset of
 * model vendors.</p>
 */
public class ModelRegistry {

    public record ProviderRuntime(String id, AiChatProperties.Provider config, ChatClient chatClient) {
    }

    private final AiChatProperties properties;
    private final Map<String, ProviderRuntime> runtimes;

    public ModelRegistry(AiChatProperties properties, Map<String, ProviderRuntime> runtimes) {
        this.properties = properties;
        this.runtimes = Collections.unmodifiableMap(new LinkedHashMap<>(runtimes));
    }

    public ProviderRuntime require(String providerId) {
        ProviderRuntime runtime = runtimes.get(providerId);
        if (runtime == null) {
            throw new UnknownProviderException(providerId, runtimes.keySet());
        }
        return runtime;
    }

    public boolean isAvailable(String providerId) {
        return runtimes.containsKey(providerId);
    }

    public Set<String> availableIds() {
        return runtimes.keySet();
    }

    public AiChatProperties properties() {
        return properties;
    }

    /** Public, key-free view for GET /api/models. */
    public List<ModelDescriptor> descriptors() {
        return properties.getProviders().entrySet().stream()
                .map(entry -> {
                    String id = entry.getKey();
                    AiChatProperties.Provider p = entry.getValue();
                    return new ModelDescriptor(id, p.getModel(), p.getBaseUrl(),
                            p.isStreaming(), runtimes.containsKey(id));
                })
                .toList();
    }
}
