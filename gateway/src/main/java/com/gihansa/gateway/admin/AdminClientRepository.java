package com.gihansa.gateway.admin;

import static com.gihansa.gateway.admin.AdminModels.*;

import java.time.Instant;
import java.util.Arrays;
import java.util.Set;
import java.util.UUID;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.r2dbc.core.DatabaseClient;
import org.springframework.stereotype.Repository;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

@Repository
@ConditionalOnProperty(name = "gateway.security.enabled", havingValue = "true")
public final class AdminClientRepository {
    private final DatabaseClient database;

    public AdminClientRepository(DatabaseClient database) {
        this.database = database;
    }

    public Mono<Void> createClient(UUID id, CreateClientRequest request) {
        return database.sql("INSERT INTO api_clients(id,name,scopes) VALUES(:id,:name,:scopes)")
                .bind("id", id).bind("name", request.name()).bind("scopes", array(request.scopes()))
                .fetch().rowsUpdated().then();
    }

    public Mono<Void> updateClient(UUID id, UpdateClientRequest request) {
        Mono<Void> result = Mono.empty();
        if (request.enabled() != null) {
            result = result.then(database.sql("UPDATE api_clients SET enabled=:enabled,updated_at=now() WHERE id=:id")
                    .bind("enabled", request.enabled()).bind("id", id).fetch().rowsUpdated().then());
        }
        if (request.scopes() != null) {
            result = result.then(database.sql("UPDATE api_clients SET scopes=:scopes,updated_at=now() WHERE id=:id")
                    .bind("scopes", array(request.scopes())).bind("id", id).fetch().rowsUpdated().then());
        }
        return result;
    }

    public Mono<Void> upsertLimit(UUID id, ClientLimitInput limit) {
        if (limit == null) {
            return Mono.empty();
        }
        return database.sql("""
                INSERT INTO client_limit_overrides(client_id,policy_key,capacity,refill_tokens,refill_period_ms)
                VALUES(:id,'default-http',:capacity,:refill,:period)
                ON CONFLICT(client_id,policy_key) DO UPDATE SET capacity=:capacity,refill_tokens=:refill,
                    refill_period_ms=:period
                """).bind("id", id).bind("capacity", limit.capacity())
                .bind("refill", limit.refillTokens()).bind("period", limit.refillPeriodMillis())
                .fetch().rowsUpdated().then();
    }

    public Mono<ClientView> find(UUID id) {
        return database.sql("""
                SELECT c.*, l.capacity, l.refill_tokens, l.refill_period_ms
                FROM api_clients c LEFT JOIN client_limit_overrides l
                  ON l.client_id=c.id AND l.policy_key='default-http' WHERE c.id=:id
                """).bind("id", id).map((row, metadata) -> view(row)).one();
    }

    public Flux<ClientView> findAll() {
        return database.sql("""
                SELECT c.*, l.capacity, l.refill_tokens, l.refill_period_ms
                FROM api_clients c LEFT JOIN client_limit_overrides l
                  ON l.client_id=c.id AND l.policy_key='default-http' ORDER BY c.created_at
                """).map((row, metadata) -> view(row)).all();
    }

    public Mono<Void> createKey(String keyId, UUID clientId, String hmac, Instant expiresAt) {
        DatabaseClient.GenericExecuteSpec query = database.sql("""
                INSERT INTO api_credentials(key_id,client_id,secret_hmac,expires_at)
                VALUES(:keyId,:clientId,:hmac,:expiresAt)
                """).bind("keyId", keyId).bind("clientId", clientId).bind("hmac", hmac);
        query = expiresAt == null ? query.bindNull("expiresAt", Instant.class) : query.bind("expiresAt", expiresAt);
        return query.fetch().rowsUpdated().then();
    }

    public Flux<KeyView> keys(UUID clientId) {
        return database.sql("""
                SELECT key_id,created_at,expires_at,revoked_at FROM api_credentials
                WHERE client_id=:clientId ORDER BY created_at DESC
                """).bind("clientId", clientId).map((row, metadata) -> new KeyView(
                row.get("key_id", String.class), row.get("created_at", Instant.class),
                row.get("expires_at", Instant.class), row.get("revoked_at", Instant.class))).all();
    }

    public Mono<Void> revokeKey(UUID clientId, String keyId) {
        return database.sql("""
                UPDATE api_credentials SET revoked_at=now()
                WHERE client_id=:clientId AND key_id=:keyId AND revoked_at IS NULL
                """).bind("clientId", clientId).bind("keyId", keyId).fetch().rowsUpdated().then();
    }

    public Mono<Void> audit(String actor, String action, String targetType, String targetId, String requestId) {
        DatabaseClient.GenericExecuteSpec query = database.sql("""
                INSERT INTO admin_audit_events(id,actor,action,target_type,target_id,request_id)
                VALUES(:id,:actor,:action,:targetType,:targetId,:requestId)
                """).bind("id", UUID.randomUUID()).bind("actor", actor).bind("action", action)
                .bind("targetType", targetType).bind("targetId", targetId);
        query = requestId == null ? query.bindNull("requestId", String.class) : query.bind("requestId", requestId);
        return query.fetch().rowsUpdated().then();
    }

    private ClientView view(io.r2dbc.spi.Row row) {
        Long capacity = row.get("capacity", Long.class);
        ClientLimitInput limit = capacity == null ? null : new ClientLimitInput(capacity,
                row.get("refill_tokens", Long.class), row.get("refill_period_ms", Long.class));
        return new ClientView(row.get("id", UUID.class), row.get("name", String.class),
                Boolean.TRUE.equals(row.get("enabled", Boolean.class)), set(row.get("scopes", String[].class)),
                limit, row.get("created_at", Instant.class), row.get("updated_at", Instant.class));
    }

    private String[] array(Set<String> values) {
        return values == null ? new String[0] : values.toArray(String[]::new);
    }

    private Set<String> set(String[] values) {
        return values == null ? Set.of() : Set.copyOf(Arrays.asList(values));
    }
}
