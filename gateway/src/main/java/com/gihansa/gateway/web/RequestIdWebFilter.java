package com.gihansa.gateway.web;

import java.util.UUID;

import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ServerWebExchange;
import org.springframework.web.server.WebFilter;
import org.springframework.web.server.WebFilterChain;
import reactor.core.publisher.Mono;

@Component
@Order(Ordered.HIGHEST_PRECEDENCE)
public final class RequestIdWebFilter implements WebFilter {
    @Override
    public Mono<Void> filter(ServerWebExchange exchange, WebFilterChain chain) {
        String provided = exchange.getRequest().getHeaders().getFirst("X-Request-Id");
        String requestId = provided != null && provided.matches("[A-Za-z0-9._-]{1,128}")
                ? provided : UUID.randomUUID().toString();
        ServerWebExchange identified = exchange.mutate()
                .request(request -> request.headers(headers -> headers.set("X-Request-Id", requestId)))
                .build();
        identified.getResponse().getHeaders().set("X-Request-Id", requestId);
        return chain.filter(identified);
    }
}
