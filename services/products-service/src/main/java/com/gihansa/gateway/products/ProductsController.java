package com.gihansa.gateway.products;

import java.util.List;
import java.util.Map;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RestController;

import reactor.core.publisher.Mono;

@RestController
public class ProductsController {

    @GetMapping("/products")
    Mono<Map<String, Object>> products() {
        return Mono.just(Map.of(
                "service", "products-service",
                "products", List.of("keyboard", "mouse")));
    }

    @GetMapping("/products/{id}")
    Mono<Map<String, Object>> product(@PathVariable String id) {
        return Mono.just(Map.of("service", "products-service", "productId", id));
    }
}
