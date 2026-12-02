package com.example.aichat.gateway;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.cloud.gateway.filter.GatewayFilterChain;
import org.springframework.cloud.gateway.filter.GlobalFilter;
import org.springframework.core.Ordered;
import org.springframework.http.server.reactive.ServerHttpRequest;
import org.springframework.http.server.reactive.ServerHttpResponse;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;
import org.springframework.web.server.ServerWebExchange;
import reactor.core.publisher.Mono;

import java.util.UUID;
import java.util.concurrent.TimeUnit;

/**
 * Edge observability: correlation id + access log.
 *
 * <p>Critically, this filter never touches the response body, so SSE streams are
 * passed through chunk-by-chunk without buffering (buffering would destroy the
 * "typing" effect of a streaming chat).</p>
 */
@Component
public class RequestAuditFilter implements GlobalFilter, Ordered {

    private static final Logger log = LoggerFactory.getLogger(RequestAuditFilter.class);
    private static final String REQUEST_ID = "X-Request-Id";

    @Override
    public Mono<Void> filter(ServerWebExchange exchange, GatewayFilterChain chain) {
        String incoming = exchange.getRequest().getHeaders().getFirst(REQUEST_ID);
        String requestId = StringUtils.hasText(incoming) ? incoming : UUID.randomUUID().toString();

        ServerHttpRequest request = exchange.getRequest().mutate()
                .header(REQUEST_ID, requestId)
                .build();
        ServerHttpResponse response = exchange.getResponse();
        response.getHeaders().set(REQUEST_ID, requestId);

        long start = System.nanoTime();
        String method = request.getMethod().name();
        String path = request.getPath().value();

        return chain.filter(exchange.mutate().request(request).build())
                .doFinally(signal -> log.info("gateway method={} path={} status={} elapsedMs={} requestId={}",
                        method, path, response.getStatusCode(),
                        TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - start), requestId));
    }

    @Override
    public int getOrder() {
        return Ordered.HIGHEST_PRECEDENCE;
    }
}
