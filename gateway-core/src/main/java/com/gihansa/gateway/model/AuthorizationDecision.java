package com.gihansa.gateway.model;

import java.util.Set;

public record AuthorizationDecision(boolean allowed, Set<String> missingScopes) {
    public AuthorizationDecision {
        missingScopes = missingScopes == null ? Set.of() : Set.copyOf(missingScopes);
    }
}
