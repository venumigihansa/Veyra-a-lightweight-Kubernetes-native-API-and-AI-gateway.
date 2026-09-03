package com.gihansa.controlplane.security;

import java.nio.charset.StandardCharsets;
import java.util.UUID;

import org.springframework.core.io.buffer.DataBuffer;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ServerWebExchange;
import reactor.core.publisher.Mono;
import tools.jackson.databind.ObjectMapper;

@Component
public final class ControlPlaneErrorHandler {
    private final ObjectMapper objectMapper;

    public ControlPlaneErrorHandler(ObjectMapper objectMapper) {
        this.objectMapper = objectMapper;
    }

    public Mono<Void> unauthorized(ServerWebExchange exchange) {
        exchange.getResponse().getHeaders().set(HttpHeaders.WWW_AUTHENTICATE,
                "Bearer realm=\"gateway-control-plane\"");
        return write(exchange, HttpStatus.UNAUTHORIZED, "AUTHENTICATION_REQUIRED",
                "A valid administrator credential is required");
    }

    public Mono<Void> forbidden(ServerWebExchange exchange) {
        return write(exchange, HttpStatus.FORBIDDEN, "INSUFFICIENT_SCOPE",
                "The authenticated identity is not a gateway administrator");
    }

    private Mono<Void> write(ServerWebExchange exchange, HttpStatus status, String code, String message) {
        if (exchange.getResponse().isCommitted()) {
            return Mono.empty();
        }
        String requestId = exchange.getRequest().getHeaders().getFirst("X-Request-Id");
        if (requestId == null) {
            requestId = UUID.randomUUID().toString();
        }
        byte[] json;
        try {
            json = objectMapper.writeValueAsBytes(new ApiError(code, message, status.value(), requestId));
        } catch (Exception ignored) {
            json = "{\"code\":\"SECURITY_ERROR\"}".getBytes(StandardCharsets.UTF_8);
        }
        exchange.getResponse().setStatusCode(status);
        exchange.getResponse().getHeaders().setContentType(MediaType.APPLICATION_JSON);
        exchange.getResponse().getHeaders().setContentLength(json.length);
        DataBuffer buffer = exchange.getResponse().bufferFactory().wrap(json);
        return exchange.getResponse().writeWith(Mono.just(buffer));
    }

    private record ApiError(String code, String message, int status, String requestId) {
    }
}
