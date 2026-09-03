package com.gihansa.gateway.policy;

import java.time.Duration;
import java.util.UUID;

import com.gihansa.gateway.config.GatewaySecurityProperties;
import com.gihansa.gateway.model.TokenBucketPolicy;
import com.gihansa.gateway.error.GatewayExceptions;
import com.gihansa.gateway.error.GatewayException;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.r2dbc.core.DatabaseClient;
import org.springframework.stereotype.Service;
import org.springframework.data.redis.core.ReactiveStringRedisTemplate;
import reactor.core.publisher.Mono;

@Service
@ConditionalOnProperty(name = "gateway.security.enabled", havingValue = "true")
public final class ClientPolicyService {
    private final DatabaseClient database;
    private final GatewaySecurityProperties properties;
    private final ReactiveStringRedisTemplate redis;

    public ClientPolicyService(DatabaseClient database, GatewaySecurityProperties properties,
                               ReactiveStringRedisTemplate redis) {
        this.database = database;
        this.properties = properties;
        this.redis = redis;
    }

    public Mono<TokenBucketPolicy> httpPolicy(String clientId) {
        UUID id;
        try { id = UUID.fromString(clientId); } catch (IllegalArgumentException ignored) {
            return Mono.justOrEmpty(properties.defaultClientLimit());
        }
        String key = "gateway:policy:client:" + id;
        return redis.opsForValue().get(key).map(this::decode).switchIfEmpty(database.sql("""
                SELECT capacity,refill_tokens,refill_period_ms FROM client_limit_overrides
                WHERE client_id=:id AND policy_key='default-http'
                """).bind("id", id).map((row, metadata) -> new TokenBucketPolicy(
                row.get("capacity", Long.class), row.get("refill_tokens", Long.class),
                Duration.ofMillis(row.get("refill_period_ms", Long.class)))).one()
                .switchIfEmpty(Mono.justOrEmpty(properties.defaultClientLimit()))
                .flatMap(policy -> redis.opsForValue().set(key, encode(policy), properties.apiKeyCacheTtl())
                        .thenReturn(policy)))
                .onErrorMap(failure -> !(failure instanceof GatewayException),
                        GatewayExceptions::rateLimiterUnavailable);
    }

    public Mono<Void> evict(UUID clientId) {
        return redis.delete("gateway:policy:client:" + clientId).then();
    }

    private String encode(TokenBucketPolicy policy) {
        return policy.capacity() + ":" + policy.refillTokens() + ":" + policy.refillPeriod().toMillis();
    }

    private TokenBucketPolicy decode(String value) {
        String[] fields = value.split(":");
        return new TokenBucketPolicy(Long.parseLong(fields[0]), Long.parseLong(fields[1]),
                Duration.ofMillis(Long.parseLong(fields[2])));
    }
}
