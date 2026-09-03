package com.gihansa.controlplane.admin;

import static com.gihansa.controlplane.admin.AdminModels.*;

import java.security.SecureRandom;
import java.time.Instant;
import java.util.Base64;
import java.util.UUID;

import com.gihansa.controlplane.security.ApiKeyHasher;
import com.gihansa.controlplane.sync.ConfigurationChangePublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.reactive.TransactionalOperator;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

@Service
public final class AdminClientService {
    private final AdminClientRepository repository;
    private final ApiKeyHasher apiKeys;
    private final SecureRandom random = new SecureRandom();
    private final ConfigurationChangePublisher changes;
    private final TransactionalOperator transactions;

    public AdminClientService(AdminClientRepository repository, ApiKeyHasher apiKeys,
                              ConfigurationChangePublisher changes, TransactionalOperator transactions) {
        this.repository = repository;
        this.apiKeys = apiKeys;
        this.changes = changes;
        this.transactions = transactions;
    }

    public Mono<ClientView> create(CreateClientRequest request, String actor, String requestId) {
        UUID id = UUID.randomUUID();
        return repository.createClient(id, request).then(repository.upsertLimit(id, request.requestLimit()))
                .then(repository.audit(actor, "CLIENT_CREATED", "CLIENT", id.toString(), requestId))
                .then(repository.find(id)).as(transactions::transactional)
                .flatMap(client -> changes.clientChanged(id).thenReturn(client));
    }

    public Mono<ClientView> update(UUID id, UpdateClientRequest request, String actor, String requestId) {
        return repository.keys(id).map(KeyView::keyId).collectList().flatMap(keyIds ->
                repository.updateClient(id, request).then(repository.upsertLimit(id, request.requestLimit()))
                        .then(repository.audit(actor, "CLIENT_UPDATED", "CLIENT", id.toString(), requestId))
                        .as(transactions::transactional)
                        .then(changes.clientAndCredentialsChanged(id, keyIds))
                        .then(repository.find(id)));
    }

    public Mono<ClientView> find(UUID id) { return repository.find(id); }
    public Flux<ClientView> findAll() { return repository.findAll(); }
    public Flux<KeyView> keys(UUID id) { return repository.keys(id); }

    public Mono<CreatedKey> createKey(UUID clientId, CreateKeyRequest request, String actor, String requestId) {
        String keyId = randomToken(12);
        String secret = randomToken(32);
        String raw = "gw_" + keyId + "." + secret;
        return repository.createKey(keyId, clientId, apiKeys.hash(secret), request.expiresAt())
                .then(repository.audit(actor, "KEY_CREATED", "API_KEY", keyId, requestId))
                .as(transactions::transactional)
                .then(changes.credentialChanged(keyId))
                .thenReturn(new CreatedKey(keyId, raw, request.expiresAt()));
    }

    public Mono<Void> revoke(UUID clientId, String keyId, String actor, String requestId) {
        return repository.revokeKey(clientId, keyId)
                .then(repository.audit(actor, "KEY_REVOKED", "API_KEY", keyId, requestId))
                .as(transactions::transactional).then(changes.credentialChanged(keyId));
    }

    private String randomToken(int bytes) {
        byte[] value = new byte[bytes];
        random.nextBytes(value);
        return Base64.getUrlEncoder().withoutPadding().encodeToString(value);
    }
}
