package com.gihansa.gateway.security;

import com.gihansa.gateway.model.ClientIdentity;
import com.gihansa.gateway.model.CredentialType;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;

@Component
@ConditionalOnProperty(name = "gateway.security.enabled", havingValue = "true")
public final class DefaultCredentialStatusService implements CredentialStatusService {
    private final ApiKeyService apiKeys;

    public DefaultCredentialStatusService(ApiKeyService apiKeys) { this.apiKeys = apiKeys; }

    @Override
    public Mono<Boolean> isActive(ClientIdentity identity) {
        if (identity.credentialType() == CredentialType.API_KEY) {
            return apiKeys.isCredentialActive(identity.credentialId());
        }
        return Mono.just(identity.expiresAt() == null || identity.expiresAt().isAfter(java.time.Instant.now()));
    }
}
