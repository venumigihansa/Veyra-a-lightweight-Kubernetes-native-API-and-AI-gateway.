package com.gihansa.gateway.model;

import java.time.Instant;
import java.util.Set;

public record ClientIdentity(
        String clientId,
        String subject,
        CredentialType credentialType,
        String credentialId,
        Set<String> scopes,
        Instant expiresAt) {

    public static ClientIdentity anonymous() {
        return new ClientIdentity("anonymous", "anonymous", CredentialType.ANONYMOUS,
                null, Set.of(), null);
    }

    public ClientIdentity {
        scopes = scopes == null ? Set.of() : Set.copyOf(scopes);
    }
}
