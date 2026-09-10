package com.gihansa.controlplane.security;

import java.security.Principal;
import java.util.Map;

import org.springframework.security.web.server.csrf.CsrfToken;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import reactor.core.publisher.Mono;

@RestController
@RequestMapping("/auth")
public final class AuthController {
    @GetMapping("/me")
    Mono<Map<String, String>> me(Principal principal) {
        return Mono.just(Map.of("name", principal.getName()));
    }

    @GetMapping("/csrf")
    Mono<org.springframework.http.ResponseEntity<CsrfToken>> csrf(org.springframework.web.server.ServerWebExchange exchange) {
        Mono<CsrfToken> token = exchange.getAttributeOrDefault(CsrfToken.class.getName(), Mono.empty());
        return token.map(org.springframework.http.ResponseEntity::ok)
                .defaultIfEmpty(org.springframework.http.ResponseEntity.noContent().build());
    }
}
