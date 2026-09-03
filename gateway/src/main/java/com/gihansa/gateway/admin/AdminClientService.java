package com.gihansa.gateway.admin;

import static com.gihansa.gateway.admin.AdminModels.*;

import java.security.SecureRandom;
import java.time.Instant;
import java.util.Base64;
import java.util.UUID;

import com.gihansa.gateway.security.ApiKeyService;
import com.gihansa.gateway.policy.ClientPolicyService;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Service;
import org.springframework.transaction.reactive.TransactionalOperator;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

@Service
@ConditionalOnProperty(name = "gateway.security.enabled", havingValue = "true")
public final class AdminClientService {
    private final AdminClientRepository repository;
    private final ApiKeyService apiKeys;
    private final SecureRandom random = new SecureRandom();
    private final ClientPolicyService clientPolicies;
    private final TransactionalOperator transactions;

    public AdminClientService(AdminClientRepository repository, ApiKeyService apiKeys,
                              ClientPolicyService clientPolicies, TransactionalOperator transactions) {
        this.repository = repository;
        this.apiKeys = apiKeys;
        this.clientPolicies = clientPolicies;
        this.transactions = transactions;
    }

    public Mono<ClientView> create(CreateClientRequest request, String actor, String requestId) {
        UUID id = UUID.randomUUID();
        return repository.createClient(id, request).then(repository.upsertLimit(id, request.requestLimit()))
                .then(repository.audit(actor, "CLIENT_CREATED", "CLIENT", id.toString(), requestId))
                .then(repository.find(id)).as(transactions::transactional);
    }

    public Mono<ClientView> update(UUID id, UpdateClientRequest request, String actor, String requestId) {
        return repository.updateClient(id, request).then(repository.upsertLimit(id, request.requestLimit()))
                .then(repository.audit(actor, "CLIENT_UPDATED", "CLIENT", id.toString(), requestId))
                .as(transactions::transactional)
                .then(repository.keys(id).flatMap(key -> apiKeys.evict(key.keyId())).then())
                .then(clientPolicies.evict(id))
                .then(repository.find(id));
    }

    public Mono<ClientView> find(UUID id) { return repository.find(id); }
    public Flux<ClientView> findAll() { return repository.findAll(); }
    public Flux<KeyView> keys(UUID id) { return repository.keys(id); }

    public Mono<CreatedKey> createKey(UUID clientId, CreateKeyRequest request, String actor, String requestId) {
        String keyId = randomToken(12);
        String secret = randomToken(32);
        String raw = "gw_" + keyId + "." + secret;
        return repository.createKey(keyId, clientId, apiKeys.hmac(secret), request.expiresAt())
                .then(repository.audit(actor, "KEY_CREATED", "API_KEY", keyId, requestId))
                .as(transactions::transactional)
                .thenReturn(new CreatedKey(keyId, raw, request.expiresAt()));
    }

    public Mono<Void> revoke(UUID clientId, String keyId, String actor, String requestId) {
        return repository.revokeKey(clientId, keyId)
                .then(repository.audit(actor, "KEY_REVOKED", "API_KEY", keyId, requestId))
                .as(transactions::transactional).then(apiKeys.evict(keyId));
    }

    private String randomToken(int bytes) {
        byte[] value = new byte[bytes];
        random.nextBytes(value);
        return Base64.getUrlEncoder().withoutPadding().encodeToString(value);
    }
}
