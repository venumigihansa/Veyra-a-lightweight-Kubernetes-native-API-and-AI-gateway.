package com.gihansa.gateway.security;

import java.time.Instant;
import java.util.Set;
import java.util.UUID;

public record ApiCredentialRecord(
        String keyId,
        UUID clientId,
        String clientName,
        String secretHmac,
        boolean enabled,
        Set<String> scopes,
        Instant expiresAt,
        Instant revokedAt) {
    public ApiCredentialRecord {
        scopes = scopes == null ? Set.of() : Set.copyOf(scopes);
    }

    public boolean active(Instant now) {
        return enabled && revokedAt == null && (expiresAt == null || expiresAt.isAfter(now));
    }
}
