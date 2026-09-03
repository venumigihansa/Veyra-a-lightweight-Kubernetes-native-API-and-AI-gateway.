package com.gihansa.gateway.admin;

import static com.gihansa.gateway.admin.AdminModels.*;

import java.security.Principal;
import java.util.UUID;

import jakarta.validation.Valid;
import com.gihansa.gateway.model.GatewayError;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ServerWebExchange;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

@RestController
@RequestMapping("/internal/admin/clients")
@ConditionalOnProperty(name = "gateway.security.enabled", havingValue = "true")
public final class AdminClientController {
    private final AdminClientService service;

    public AdminClientController(AdminClientService service) { this.service = service; }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    Mono<ClientView> create(@Valid @RequestBody CreateClientRequest request, Principal actor,
                            ServerWebExchange exchange) {
        return service.create(request, actor.getName(), requestId(exchange));
    }

    @GetMapping
    Flux<ClientView> all() { return service.findAll(); }

    @GetMapping("/{clientId}")
    Mono<ClientView> one(@PathVariable UUID clientId) { return service.find(clientId); }

    @PatchMapping("/{clientId}")
    Mono<ClientView> update(@PathVariable UUID clientId, @Valid @RequestBody UpdateClientRequest request,
                            Principal actor, ServerWebExchange exchange) {
        return service.update(clientId, request, actor.getName(), requestId(exchange));
    }

    @PostMapping("/{clientId}/keys")
    @ResponseStatus(HttpStatus.CREATED)
    Mono<CreatedKey> createKey(@PathVariable UUID clientId, @RequestBody(required = false) CreateKeyRequest request,
                               Principal actor, ServerWebExchange exchange) {
        return service.createKey(clientId, request == null ? new CreateKeyRequest(null) : request,
                actor.getName(), requestId(exchange));
    }

    @GetMapping("/{clientId}/keys")
    Flux<KeyView> keys(@PathVariable UUID clientId) { return service.keys(clientId); }

    @PostMapping("/{clientId}/keys/{keyId}/revoke")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    Mono<Void> revoke(@PathVariable UUID clientId, @PathVariable String keyId, Principal actor,
                      ServerWebExchange exchange) {
        return service.revoke(clientId, keyId, actor.getName(), requestId(exchange));
    }

    private String requestId(ServerWebExchange exchange) {
        return exchange.getRequest().getHeaders().getFirst("X-Request-Id");
    }
}
