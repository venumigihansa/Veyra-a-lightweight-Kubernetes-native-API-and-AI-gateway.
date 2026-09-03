package com.gihansa.gateway.security;

import java.security.Principal;
import java.util.Map;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.security.web.server.csrf.CsrfToken;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import reactor.core.publisher.Mono;

@RestController
@RequestMapping("/auth")
@ConditionalOnProperty(name = "gateway.security.enabled", havingValue = "true")
public final class AuthController {
    @GetMapping("/me")
    Mono<Map<String, String>> me(Principal principal) {
        return Mono.just(Map.of("name", principal.getName()));
    }

    @GetMapping("/csrf")
    Mono<CsrfToken> csrf(Mono<CsrfToken> token) {
        return token;
    }
}
