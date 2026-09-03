package com.gihansa.gateway.websocket;

import java.util.List;
import java.util.UUID;

import com.gihansa.gateway.error.GatewayException;
import com.gihansa.gateway.error.GatewayExceptions;
import com.gihansa.gateway.model.ClientIdentity;
import com.gihansa.gateway.model.WebSocketLimitPolicy;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.core.io.ClassPathResource;
import org.springframework.data.redis.core.ReactiveStringRedisTemplate;
import org.springframework.data.redis.core.script.RedisScript;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;

@Component
@ConditionalOnProperty(name = "gateway.security.enabled", havingValue = "true")
public final class RedisWebSocketLeaseManager implements WebSocketLeaseManager {
    private static final RedisScript<Long> ACQUIRE = RedisScript.of(
            new ClassPathResource("redis/ws-lease-acquire.lua"), Long.class);
    private static final RedisScript<Long> RENEW = RedisScript.of(
            new ClassPathResource("redis/ws-lease-renew.lua"), Long.class);

    private final ReactiveStringRedisTemplate redis;

    public RedisWebSocketLeaseManager(ReactiveStringRedisTemplate redis) { this.redis = redis; }

    @Override
    public Mono<ConnectionLease> acquire(String policyKey, WebSocketLimitPolicy policy, ClientIdentity identity) {
        if (policy.concurrentConnections() <= 0) {
            return Mono.empty();
        }
        String key = "gateway:ws:connections:" + policyKey + ":" + identity.clientId();
        String id = UUID.randomUUID().toString();
        return redis.execute(ACQUIRE, List.of(key), id,
                        Integer.toString(policy.concurrentConnections()), Long.toString(policy.leaseDuration().toMillis()))
                .next().flatMap(allowed -> allowed == 1
                        ? Mono.just(new ConnectionLease(key, id, policy.heartbeatInterval(), policy.leaseDuration()))
                        : Mono.error(GatewayExceptions.tooManyRequests(1)))
                .onErrorMap(failure -> !(failure instanceof GatewayException),
                        GatewayExceptions::rateLimiterUnavailable);
    }

    @Override
    public Mono<Void> heartbeat(ConnectionLease lease) {
        return redis.execute(RENEW, List.of(lease.key()), lease.connectionId(),
                        Long.toString(lease.leaseDuration().toMillis()))
                .next().flatMap(updated -> updated == 1 ? Mono.<Void>empty()
                        : Mono.error(GatewayExceptions.rateLimiterUnavailable(
                                new IllegalStateException("WebSocket lease expired"))))
                .onErrorMap(failure -> !(failure instanceof GatewayException),
                        GatewayExceptions::rateLimiterUnavailable);
    }

    @Override
    public Mono<Void> release(ConnectionLease lease) {
        return redis.opsForZSet().remove(lease.key(), lease.connectionId()).then();
    }
}
