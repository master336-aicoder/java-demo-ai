package com.example.aichat.service.config;

import com.example.aichat.service.core.ModelRegistry;
import com.example.aichat.service.core.ModelRegistry.ProviderRuntime;
import io.micrometer.observation.ObservationRegistry;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.openai.OpenAiChatModel;
import org.springframework.ai.openai.OpenAiChatOptions;
import org.springframework.ai.openai.api.OpenAiApi;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.http.client.reactive.ReactorClientHttpConnector;
import org.springframework.retry.policy.NeverRetryPolicy;
import org.springframework.retry.support.RetryTemplate;
import org.springframework.util.StringUtils;
import org.springframework.web.client.RestClient;
import org.springframework.web.reactive.function.client.WebClient;
import reactor.netty.http.client.HttpClient;

import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Turns YAML provider definitions into real Spring AI {@link ChatClient} instances.
 *
 * <p>Why not rely on Spring Boot's OpenAI auto-configuration? It creates exactly ONE
 * ChatModel from {@code spring.ai.openai.*}. A multi-vendor gateway needs one client per
 * endpoint, so we build them explicitly and disable the auto-configuration in
 * application.yml. Every provider uses the same OpenAI-compatible protocol, which is
 * why a single {@link OpenAiChatModel} type covers Qwen, DeepSeek, Zhipu, Moonshot,
 * OpenAI and a local Ollama server.</p>
 */
@Configuration(proxyBeanMethods = false)
public class MultiModelConfig {

    private static final Logger log = LoggerFactory.getLogger(MultiModelConfig.class);

    @Bean
    public ModelRegistry modelRegistry(AiChatProperties props) {
        Duration timeout = props.getRequestTimeout();
        Map<String, ProviderRuntime> runtimes = new LinkedHashMap<>();

        for (Map.Entry<String, AiChatProperties.Provider> entry : props.getProviders().entrySet()) {
            String id = entry.getKey();
            AiChatProperties.Provider p = entry.getValue();

            if (!p.isEnabled()) {
                log.info("Provider [{}] disabled by configuration, skipping", id);
                continue;
            }
            if (!StringUtils.hasText(p.getBaseUrl())
                    || !StringUtils.hasText(p.getApiKey())
                    || !StringUtils.hasText(p.getModel())) {
                log.info("Provider [{}] has no baseUrl/apiKey/model, skipping (set the matching env var to enable)", id);
                continue;
            }

            try {
                OpenAiApi api = OpenAiApi.builder()
                        .baseUrl(stripTrailingSlash(p.getBaseUrl()))
                        .apiKey(p.getApiKey())
                        .completionsPath(p.getCompletionsPath())
                        .restClientBuilder(restClientBuilder(timeout))
                        .webClientBuilder(webClientBuilder(timeout))
                        .build();

                OpenAiChatModel chatModel = OpenAiChatModel.builder()
                        .openAiApi(api)
                        .defaultOptions(defaultOptions(p))
                        .retryTemplate(noRetryTemplate())
                        .observationRegistry(ObservationRegistry.NOOP)
                        .build();

                runtimes.put(id, new ProviderRuntime(id, p, ChatClient.create(chatModel)));
                log.info("Registered provider [{}]: model={}, baseUrl={}", id, p.getModel(), p.getBaseUrl());
            } catch (RuntimeException ex) {
                // A broken vendor config must not take down the whole service, but it must be loud.
                log.error("Failed to register provider [{}], it will be reported as unavailable: {}",
                        id, ex.toString());
            }
        }

        if (runtimes.isEmpty()) {
            log.warn("No usable model provider registered. Set QWEN_API_KEY (or another provider key) before starting.");
        }
        return new ModelRegistry(props, runtimes);
    }

    private static OpenAiChatOptions defaultOptions(AiChatProperties.Provider p) {
        OpenAiChatOptions.Builder builder = OpenAiChatOptions.builder().model(p.getModel());
        if (p.getTemperature() != null) {
            builder.temperature(p.getTemperature());
        }
        if (p.getMaxTokens() != null) {
            builder.maxTokens(p.getMaxTokens());
        }
        return builder.build();
    }

    private static RestClient.Builder restClientBuilder(Duration timeout) {
        SimpleClientHttpRequestFactory factory = new SimpleClientHttpRequestFactory();
        factory.setConnectTimeout(Duration.ofSeconds(10));
        factory.setReadTimeout(timeout);
        return RestClient.builder().requestFactory(factory);
    }

    private static WebClient.Builder webClientBuilder(Duration timeout) {
        HttpClient httpClient = HttpClient.create().responseTimeout(timeout);
        return WebClient.builder().clientConnector(new ReactorClientHttpConnector(httpClient));
    }

    /**
     * Chat completions are NOT idempotent: an automatic retry can double-charge and
     * duplicate a user-visible answer. Retry policy therefore belongs to the caller,
     * not silently inside the model client.
     */
    private static RetryTemplate noRetryTemplate() {
        RetryTemplate template = new RetryTemplate();
        template.setRetryPolicy(new NeverRetryPolicy());
        return template;
    }

    private static String stripTrailingSlash(String url) {
        return url.endsWith("/") ? url.substring(0, url.length() - 1) : url;
    }
}
