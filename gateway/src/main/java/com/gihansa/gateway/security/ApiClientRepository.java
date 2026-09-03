package com.gihansa.gateway.security;

import java.time.Instant;
import java.util.Arrays;
import java.util.Set;
import java.util.UUID;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.r2dbc.core.DatabaseClient;
import org.springframework.stereotype.Repository;
import reactor.core.publisher.Mono;

@Repository
@ConditionalOnProperty(name = "gateway.security.enabled", havingValue = "true")
public final class ApiClientRepository {
    private final DatabaseClient database;

    public ApiClientRepository(DatabaseClient database) {
        this.database = database;
    }

    public Mono<ApiCredentialRecord> findCredential(String keyId) {
        return database.sql("""
                SELECT k.key_id, k.client_id, c.name, k.secret_hmac, c.enabled,
                       c.scopes, k.expires_at, k.revoked_at
                FROM api_credentials k JOIN api_clients c ON c.id = k.client_id
                WHERE k.key_id = :keyId
                """)
                .bind("keyId", keyId)
                .map((row, metadata) -> new ApiCredentialRecord(
                        row.get("key_id", String.class),
                        row.get("client_id", UUID.class),
                        row.get("name", String.class),
                        row.get("secret_hmac", String.class),
                        Boolean.TRUE.equals(row.get("enabled", Boolean.class)),
                        stringSet(row.get("scopes", String[].class)),
                        row.get("expires_at", Instant.class),
                        row.get("revoked_at", Instant.class)))
                .one();
    }

    private static Set<String> stringSet(String[] values) {
        return values == null ? Set.of() : Set.copyOf(Arrays.asList(values));
    }
}
