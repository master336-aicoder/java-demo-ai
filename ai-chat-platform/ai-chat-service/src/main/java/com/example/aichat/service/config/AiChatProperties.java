package com.example.aichat.service.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Type-safe, externally configurable description of every model provider.
 *
 * <p>API keys are NEVER stored in source or YAML literals: they are injected with
 * {@code ${ENV_VAR:}} placeholders. A provider without a key is skipped at startup
 * instead of failing the whole application, which keeps the multi-provider config
 * usable in every environment.</p>
 */
@ConfigurationProperties(prefix = "app.ai")
public class AiChatProperties {

    /** Provider used when the request does not specify one. */
    private String defaultProvider = "qwen";

    /** Per-request wall-clock budget for both blocking and streaming calls. */
    private Duration requestTimeout = Duration.ofSeconds(90);

    /** Max messages kept per conversation (protects the prompt budget). */
    private int maxHistoryMessages = 20;

    /** Idle conversations older than this are evicted. */
    private Duration conversationTtl = Duration.ofHours(2);

    /** Hard cap on in-memory conversations. */
    private int maxConversations = 1000;

    /** Logical provider id -> provider settings. LinkedHashMap keeps YAML order. */
    private Map<String, Provider> providers = new LinkedHashMap<>();

    public String getDefaultProvider() { return defaultProvider; }
    public void setDefaultProvider(String defaultProvider) { this.defaultProvider = defaultProvider; }

    public Duration getRequestTimeout() { return requestTimeout; }
    public void setRequestTimeout(Duration requestTimeout) { this.requestTimeout = requestTimeout; }

    public int getMaxHistoryMessages() { return maxHistoryMessages; }
    public void setMaxHistoryMessages(int maxHistoryMessages) { this.maxHistoryMessages = maxHistoryMessages; }

    public Duration getConversationTtl() { return conversationTtl; }
    public void setConversationTtl(Duration conversationTtl) { this.conversationTtl = conversationTtl; }

    public int getMaxConversations() { return maxConversations; }
    public void setMaxConversations(int maxConversations) { this.maxConversations = maxConversations; }

    public Map<String, Provider> getProviders() { return providers; }
    public void setProviders(Map<String, Provider> providers) { this.providers = providers; }

    /** One OpenAI-compatible endpoint. */
    public static class Provider {
        private String baseUrl;
        private String apiKey;
        private String model;
        private String completionsPath = "/chat/completions";
        private boolean enabled = true;
        private boolean streaming = true;
        private Double temperature;
        private Integer maxTokens;

        public String getBaseUrl() { return baseUrl; }
        public void setBaseUrl(String baseUrl) { this.baseUrl = baseUrl; }

        public String getApiKey() { return apiKey; }
        public void setApiKey(String apiKey) { this.apiKey = apiKey; }

        public String getModel() { return model; }
        public void setModel(String model) { this.model = model; }

        public String getCompletionsPath() { return completionsPath; }
        public void setCompletionsPath(String completionsPath) { this.completionsPath = completionsPath; }

        public boolean isEnabled() { return enabled; }
        public void setEnabled(boolean enabled) { this.enabled = enabled; }

        public boolean isStreaming() { return streaming; }
        public void setStreaming(boolean streaming) { this.streaming = streaming; }

        public Double getTemperature() { return temperature; }
        public void setTemperature(Double temperature) { this.temperature = temperature; }

        public Integer getMaxTokens() { return maxTokens; }
        public void setMaxTokens(Integer maxTokens) { this.maxTokens = maxTokens; }
    }
}
