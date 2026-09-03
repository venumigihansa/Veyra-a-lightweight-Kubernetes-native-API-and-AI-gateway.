package com.gihansa.gateway.security;

import java.util.HashSet;
import java.util.Set;

import com.gihansa.gateway.model.AuthenticationPolicy;
import com.gihansa.gateway.model.AuthorizationDecision;
import com.gihansa.gateway.model.ClientIdentity;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;

@Component
public final class ScopeAuthorizer implements Authorizer {
    @Override
    public Mono<AuthorizationDecision> authorize(ClientIdentity identity, AuthenticationPolicy policy) {
        Set<String> missing = new HashSet<>(policy.requiredScopes());
        missing.removeAll(identity.scopes());
        return Mono.just(new AuthorizationDecision(missing.isEmpty(), missing));
    }
}
