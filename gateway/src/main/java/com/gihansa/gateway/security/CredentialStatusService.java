package com.gihansa.gateway.security;

import com.gihansa.gateway.model.ClientIdentity;
import reactor.core.publisher.Mono;

public interface CredentialStatusService {
    Mono<Boolean> isActive(ClientIdentity identity);
}
