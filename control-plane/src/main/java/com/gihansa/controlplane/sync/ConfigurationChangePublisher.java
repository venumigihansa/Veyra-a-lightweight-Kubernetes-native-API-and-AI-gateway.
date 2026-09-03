package com.gihansa.controlplane.sync;

import java.util.List;
import java.util.UUID;

import org.springframework.data.redis.core.ReactiveStringRedisTemplate;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

@Component
public final class ConfigurationChangePublisher {
    public static final String CHANNEL = "gateway:configuration:changes";

    private final ReactiveStringRedisTemplate redis;

    public ConfigurationChangePublisher(ReactiveStringRedisTemplate redis) {
        this.redis = redis;
    }

    public Mono<Void> clientChanged(UUID clientId) {
        String event = "client:" + clientId;
        return redis.delete("gateway:policy:client:" + clientId)
                .then(redis.convertAndSend(CHANNEL, event)).then();
    }

    public Mono<Void> credentialChanged(String keyId) {
        String event = "credential:" + keyId;
        return redis.delete("gateway:auth:key:" + keyId)
                .then(redis.convertAndSend(CHANNEL, event)).then();
    }

    public Mono<Void> clientAndCredentialsChanged(UUID clientId, List<String> keyIds) {
        return clientChanged(clientId)
                .thenMany(Flux.fromIterable(keyIds).concatMap(this::credentialChanged))
                .then();
    }
}
