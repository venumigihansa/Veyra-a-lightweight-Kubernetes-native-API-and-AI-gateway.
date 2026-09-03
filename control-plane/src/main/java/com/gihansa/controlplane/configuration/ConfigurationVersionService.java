package com.gihansa.controlplane.configuration;

import static com.gihansa.controlplane.configuration.ConfigurationModels.*;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.HexFormat;
import java.util.List;
import java.util.UUID;

import tools.jackson.databind.JsonNode;
import org.springframework.stereotype.Service;
import org.springframework.transaction.reactive.TransactionalOperator;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

@Service
public final class ConfigurationVersionService {
    private final ConfigurationVersionRepository repository;
    private final ConfigurationDocumentValidator validator;
    private final TransactionalOperator transactions;

    public ConfigurationVersionService(ConfigurationVersionRepository repository,
                                       ConfigurationDocumentValidator validator,
                                       TransactionalOperator transactions) {
        this.repository = repository;
        this.validator = validator;
        this.transactions = transactions;
    }

    public Mono<ConfigurationVersion> create(CreateDraftRequest request, String actor) {
        Mono<JsonNode> source = request.document() != null ? Mono.just(request.document())
                : request.sourceVersionId() != null ? repository.find(request.sourceVersionId()).map(ConfigurationVersion::document)
                : repository.active().map(ConfigurationVersion::document)
                    .switchIfEmpty(Mono.error(new IllegalArgumentException("A document or source version is required")));
        return source.flatMap(document -> {
            UUID id = UUID.randomUUID();
            return repository.createDraft(id, document, actor).then(repository.find(id));
        });
    }

    public Mono<ConfigurationVersion> update(UUID id, UpdateDraftRequest request) {
        if (request.document() == null) return Mono.error(new IllegalArgumentException("document is required"));
        return repository.updateDraft(id, request.document()).then(repository.find(id));
    }

    public Mono<ValidationResult> validate(UUID id) {
        return repository.find(id).switchIfEmpty(Mono.error(new IllegalArgumentException("Configuration not found")))
                .map(version -> result(version.document()));
    }

    public Mono<ConfigurationVersion> publish(UUID id) {
        return repository.find(id).switchIfEmpty(Mono.error(new IllegalArgumentException("Configuration not found")))
                .flatMap(draft -> {
                    List<String> errors = validator.validate(draft.document());
                    if (!errors.isEmpty()) return Mono.error(new IllegalArgumentException(String.join("; ", errors)));
                    return repository.publish(id, checksum(draft.document())).then(repository.find(id));
                }).as(transactions::transactional);
    }

    public Mono<ConfigurationVersion> rollback(UUID id, String actor) {
        return repository.find(id).switchIfEmpty(Mono.error(new IllegalArgumentException("Configuration not found")))
                .flatMap(source -> create(new CreateDraftRequest(null, source.document()), actor))
                .flatMap(draft -> publish(draft.id()));
    }

    public Mono<ConfigurationVersion> active() { return repository.active(); }
    public Mono<ConfigurationVersion> find(UUID id) { return repository.find(id); }
    public Flux<ConfigurationVersion> all() { return repository.all(); }

    private ValidationResult result(JsonNode document) {
        List<String> errors = validator.validate(document);
        return new ValidationResult(errors.isEmpty(), errors);
    }

    private String checksum(JsonNode document) {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256")
                    .digest(document.toString().getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(digest);
        } catch (java.security.NoSuchAlgorithmException impossible) {
            throw new IllegalStateException(impossible);
        }
    }
}
