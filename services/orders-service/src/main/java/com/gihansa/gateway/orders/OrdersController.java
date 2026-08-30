package com.gihansa.gateway.orders;

import java.util.LinkedHashMap;
import java.util.Map;

import org.springframework.core.io.buffer.DataBuffer;
import org.springframework.http.MediaType;
import org.springframework.http.server.reactive.ServerHttpRequest;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RestController;

import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

@RestController
public class OrdersController {

    @GetMapping("/orders/{id}")
    Mono<Map<String, Object>> order(@PathVariable String id, ServerHttpRequest request) {
        Map<String, Object> response = new LinkedHashMap<>();
        response.put("service", "orders-service");
        response.put("orderId", id);
        response.put("path", request.getURI().getRawPath());
        response.put("query", request.getURI().getRawQuery());
        response.put("requestId", request.getHeaders().getFirst("X-Request-Id"));
        return Mono.just(response);
    }

    @PostMapping("/orders")
    Mono<Map<String, Object>> create(@RequestBody(required = false) Mono<String> body,
                                     @RequestHeader Map<String, String> headers) {
        return body.defaultIfEmpty("").map(value -> Map.of(
                "service", "orders-service",
                "body", value,
                "contentType", headers.getOrDefault("content-type", "")));
    }

    @PostMapping(value = "/orders/echo", consumes = MediaType.ALL_VALUE)
    Flux<DataBuffer> echo(@RequestBody Flux<DataBuffer> body) {
        return body;
    }
}
