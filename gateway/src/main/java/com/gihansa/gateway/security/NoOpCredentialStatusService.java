package com.gihansa.gateway.security;

import com.gihansa.gateway.model.ClientIdentity;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;

@Component
@ConditionalOnProperty(name = "gateway.security.enabled", havingValue = "false", matchIfMissing = true)
public final class NoOpCredentialStatusService implements CredentialStatusService {
    public Mono<Boolean> isActive(ClientIdentity identity) { return Mono.just(true); }
}
