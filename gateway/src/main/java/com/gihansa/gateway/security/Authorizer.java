package com.gihansa.gateway.security;

import com.gihansa.gateway.model.AuthenticationPolicy;
import com.gihansa.gateway.model.AuthorizationDecision;
import com.gihansa.gateway.model.ClientIdentity;
import reactor.core.publisher.Mono;

public interface Authorizer {
    Mono<AuthorizationDecision> authorize(ClientIdentity identity, AuthenticationPolicy policy);
}
