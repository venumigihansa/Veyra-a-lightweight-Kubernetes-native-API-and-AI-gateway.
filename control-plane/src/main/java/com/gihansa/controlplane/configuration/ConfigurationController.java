package com.gihansa.controlplane.configuration;

import static com.gihansa.controlplane.configuration.ConfigurationModels.*;
import java.security.Principal;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

@RestController
@RequestMapping("/api/v1/configuration")
public final class ConfigurationController {
    private final ConfigurationVersionService service;
    public ConfigurationController(ConfigurationVersionService service) { this.service = service; }

    @GetMapping("/active") Mono<ConfigurationVersion> active() { return service.active(); }
    @GetMapping("/versions") Flux<ConfigurationVersion> versions() { return service.all(); }

    @PostMapping("/drafts") @ResponseStatus(HttpStatus.CREATED)
    Mono<ConfigurationVersion> create(@RequestBody CreateDraftRequest request, Principal actor) {
        return service.create(request, actor.getName());
    }

    @GetMapping("/drafts/{id}") Mono<ConfigurationVersion> draft(@PathVariable UUID id) { return service.find(id); }
    @PutMapping("/drafts/{id}") Mono<ConfigurationVersion> update(@PathVariable UUID id,
            @RequestBody UpdateDraftRequest request) { return service.update(id, request); }
    @PostMapping("/drafts/{id}/validate") Mono<ValidationResult> validate(@PathVariable UUID id) {
        return service.validate(id);
    }
    @PostMapping("/drafts/{id}/publish") Mono<ConfigurationVersion> publish(@PathVariable UUID id) {
        return service.publish(id);
    }
    @PostMapping("/versions/{id}/rollback") Mono<ConfigurationVersion> rollback(
            @PathVariable UUID id, Principal actor) { return service.rollback(id, actor.getName()); }
}
