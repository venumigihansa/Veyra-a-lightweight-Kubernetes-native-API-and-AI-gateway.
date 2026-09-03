package com.gihansa.gateway.model;

import java.util.Set;

public record AuthenticationPolicy(AuthenticationMode mode, Set<String> requiredScopes) {
    public static final AuthenticationPolicy PUBLIC = new AuthenticationPolicy(AuthenticationMode.PUBLIC, Set.of());

    public AuthenticationPolicy {
        mode = mode == null ? AuthenticationMode.PUBLIC : mode;
        requiredScopes = requiredScopes == null ? Set.of() : Set.copyOf(requiredScopes);
    }
}
