package com.example.aichat.gateway;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.cloud.gateway.route.Route;
import org.springframework.cloud.gateway.route.RouteLocator;
import org.springframework.http.ResponseEntity;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/** Verifies the reactive gateway context boots and its routes are registered. */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class AiChatGatewayApplicationTests {

    @Autowired
    private TestRestTemplate rest;

    @Autowired
    private RouteLocator routeLocator;

    @Test
    void gatewayStartsAndIsHealthy() {
        ResponseEntity<String> response = rest.getForEntity("/actuator/health", String.class);
        assertEquals(200, response.getStatusCode().value());
        assertTrue(response.getBody().contains("UP"));
    }

    @Test
    void bothRoutesAreRegistered() {
        List<String> ids = routeLocator.getRoutes().map(Route::getId).collectList().block();
        assertNotNull(ids);
        assertTrue(ids.contains("ai-chat-api"), "routes: " + ids);
        assertTrue(ids.contains("ai-chat-ui"), "routes: " + ids);
    }
}
