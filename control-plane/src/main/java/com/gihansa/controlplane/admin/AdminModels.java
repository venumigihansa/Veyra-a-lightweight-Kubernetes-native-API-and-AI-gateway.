package com.gihansa.controlplane.admin;

import java.time.Instant;
import java.util.Set;
import java.util.UUID;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;

public final class AdminModels {
    private AdminModels() {
    }

    public record CreateClientRequest(
            @NotBlank @Size(max = 120) String name,
            Set<@NotBlank String> scopes,
            ClientLimitInput requestLimit) {
    }

    public record UpdateClientRequest(Boolean enabled, Set<@NotBlank String> scopes,
                                      ClientLimitInput requestLimit) {
    }

    public record ClientLimitInput(@Positive long capacity, @Positive long refillTokens,
                                   @Positive long refillPeriodMillis) {
    }

    public record ClientView(UUID id, String name, boolean enabled, Set<String> scopes,
                             ClientLimitInput requestLimit, Instant createdAt, Instant updatedAt) {
    }

    public record CreateKeyRequest(Instant expiresAt) {
    }

    public record CreatedKey(String keyId, String apiKey, Instant expiresAt) {
    }

    public record KeyView(String keyId, Instant createdAt, Instant expiresAt, Instant revokedAt) {
    }
}
