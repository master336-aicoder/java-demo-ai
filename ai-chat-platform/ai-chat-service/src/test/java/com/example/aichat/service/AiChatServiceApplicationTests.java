package com.example.aichat.service;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Full Spring context startup + HTTP contract tests. Uses an offline provider,
 * so these tests never call a real LLM endpoint.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class AiChatServiceApplicationTests {

    @LocalServerPort
    private int port;

    @Autowired
    private TestRestTemplate rest;

    private HttpEntity<String> json(String body) {
        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(MediaType.APPLICATION_JSON);
        return new HttpEntity<>(body, headers);
    }

    @Test
    void contextStartsAndHealthReportsUsableProviders() {
        ResponseEntity<String> response = rest.getForEntity("/api/health", String.class);
        assertEquals(200, response.getStatusCode().value());
        assertTrue(response.getBody().contains("UP"));
        assertTrue(response.getBody().contains("qwen"));
    }

    @Test
    void modelsEndpointListsProvidersWithoutLeakingCredentials() {
        String body = rest.getForObject("/api/models", String.class);
        assertNotNull(body);
        assertTrue(body.contains("qwen"));
        assertFalse(body.contains("test-key-not-a-real-secret"));
        assertFalse(body.contains("apiKey"));
    }

    @Test
    void blankMessageIsRejectedWith400() {
        ResponseEntity<String> response = rest.postForEntity("/api/chat",
                json("{\"message\":\"\"}"), String.class);
        assertEquals(400, response.getStatusCode().value());
        assertTrue(response.getBody().contains("40002"));
    }

    @Test
    void unknownProviderIsRejectedWith400() {
        ResponseEntity<String> response = rest.postForEntity("/api/chat",
                json("{\"message\":\"hi\",\"provider\":\"does-not-exist\"}"), String.class);
        assertEquals(400, response.getStatusCode().value());
        assertTrue(response.getBody().contains("40001"));
    }

    @Test
    void bundledWebUiIsServed() {
        ResponseEntity<String> response = rest.getForEntity("/", String.class);
        assertEquals(200, response.getStatusCode().value());
        assertTrue(response.getBody().contains("AI Chat"));
        assertTrue(response.getBody().contains("/api/chat/stream"));
    }

    @Test
    void actuatorHealthIsExposed() {
        ResponseEntity<String> response = rest.getForEntity("/actuator/health", String.class);
        assertEquals(200, response.getStatusCode().value());
    }
}
