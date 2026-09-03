package com.gihansa.gateway.error;

import java.nio.charset.StandardCharsets;

import com.gihansa.gateway.model.GatewayError;
import org.springframework.core.io.buffer.DataBuffer;
import org.springframework.http.MediaType;
import org.springframework.http.HttpHeaders;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ServerWebExchange;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.ObjectMapper;

import reactor.core.publisher.Mono;

@Component
public final class GatewayErrorHandler {
    private final ObjectMapper objectMapper;

    public GatewayErrorHandler(ObjectMapper objectMapper) {
        this.objectMapper = objectMapper;
    }

    public Mono<Void> write(ServerWebExchange exchange, Throwable failure, String requestId) {
        if (exchange.getResponse().isCommitted()) {
            return Mono.error(failure);
        }
        GatewayException exception = failure instanceof GatewayException gatewayException
                ? gatewayException
                : new GatewayException("INTERNAL_GATEWAY_ERROR",
                        org.springframework.http.HttpStatus.INTERNAL_SERVER_ERROR,
                        "The gateway could not process the request", failure);
        GatewayError error = new GatewayError(
                exception.code(), exception.getMessage(), exception.status().value(), requestId);
        byte[] json = serialize(error);
        exchange.getResponse().setStatusCode(exception.status());
        if (exception.status() == org.springframework.http.HttpStatus.UNAUTHORIZED) {
            exchange.getResponse().getHeaders().set(HttpHeaders.WWW_AUTHENTICATE, "Bearer realm=\"api-gateway\"");
        }
        exchange.getResponse().getHeaders().setContentType(MediaType.APPLICATION_JSON);
        exchange.getResponse().getHeaders().setContentLength(json.length);
        DataBuffer buffer = exchange.getResponse().bufferFactory().wrap(json);
        return exchange.getResponse().writeWith(Mono.just(buffer));
    }

    private byte[] serialize(GatewayError error) {
        try {
            return objectMapper.writeValueAsBytes(error);
        } catch (JacksonException ignored) {
            return "{\"code\":\"INTERNAL_GATEWAY_ERROR\",\"message\":\"Serialization failed\",\"status\":500}"
                    .getBytes(StandardCharsets.UTF_8);
        }
    }
}
