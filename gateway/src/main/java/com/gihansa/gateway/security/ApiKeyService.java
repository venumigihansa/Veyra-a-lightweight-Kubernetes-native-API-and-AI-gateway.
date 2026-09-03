package com.gihansa.gateway.security;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Clock;
import java.time.Instant;
import java.util.Base64;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;

import com.gihansa.gateway.config.GatewaySecurityProperties;
import com.gihansa.gateway.error.GatewayExceptions;
import com.gihansa.gateway.model.ClientIdentity;
import com.gihansa.gateway.model.CredentialType;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.data.redis.core.ReactiveStringRedisTemplate;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Mono;
import tools.jackson.databind.ObjectMapper;

@Service
@ConditionalOnProperty(name = "gateway.security.enabled", havingValue = "true")
public final class ApiKeyService {
    private static final Pattern API_KEY = Pattern.compile("^gw_([A-Za-z0-9_-]{8,64})\\.([A-Za-z0-9_-]{32,})$");

    private final ApiClientRepository clients;
    private final ReactiveStringRedisTemplate redis;
    private final GatewaySecurityProperties properties;
    private final ObjectMapper objectMapper;
    private final Clock clock = Clock.systemUTC();

    public ApiKeyService(ApiClientRepository clients, ReactiveStringRedisTemplate redis,
                         GatewaySecurityProperties properties, ObjectMapper objectMapper) {
        this.clients = clients;
        this.redis = redis;
        this.properties = properties;
        this.objectMapper = objectMapper;
        if (properties.apiKeyPepper() == null || properties.apiKeyPepper().isBlank()) {
            throw new IllegalStateException("GATEWAY_API_KEY_PEPPER must be configured when security is enabled");
        }
    }

    public Mono<ClientIdentity> authenticate(String rawKey) {
        Matcher matcher = API_KEY.matcher(rawKey == null ? "" : rawKey);
        if (!matcher.matches()) {
            return Mono.error(GatewayExceptions.unauthorized());
        }
        String keyId = matcher.group(1);
        String secret = matcher.group(2);
        return load(keyId)
                .filter(record -> record.active(clock.instant()))
                .filter(record -> constantTimeEquals(record.secretHmac(), hmac(secret)))
                .map(record -> new ClientIdentity(record.clientId().toString(), record.clientName(),
                        CredentialType.API_KEY, record.keyId(), record.scopes(), record.expiresAt()))
                .switchIfEmpty(Mono.error(GatewayExceptions.unauthorized()))
                .onErrorMap(failure -> !(failure instanceof com.gihansa.gateway.error.GatewayException),
                        GatewayExceptions::authenticationUnavailable);
    }

    public String hmac(String secret) {
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(properties.apiKeyPepper().getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
            return Base64.getEncoder().encodeToString(mac.doFinal(secret.getBytes(StandardCharsets.UTF_8)));
        } catch (Exception failure) {
            throw new IllegalStateException("HMAC-SHA-256 is unavailable", failure);
        }
    }

    public Mono<Void> evict(String keyId) {
        return redis.delete(cacheKey(keyId)).then();
    }

    public Mono<Boolean> isCredentialActive(String keyId) {
        if (keyId == null) {
            return Mono.just(false);
        }
        return load(keyId).map(record -> record.active(clock.instant())).defaultIfEmpty(false)
                .onErrorMap(failure -> !(failure instanceof com.gihansa.gateway.error.GatewayException),
                        GatewayExceptions::authenticationUnavailable);
    }

    private Mono<ApiCredentialRecord> load(String keyId) {
        String cacheKey = cacheKey(keyId);
        return redis.opsForValue().get(cacheKey)
                .flatMap(this::read)
                .switchIfEmpty(clients.findCredential(keyId)
                        .flatMap(record -> write(cacheKey, record).thenReturn(record)));
    }

    private Mono<ApiCredentialRecord> read(String json) {
        try {
            return Mono.just(objectMapper.readValue(json, ApiCredentialRecord.class));
        } catch (Exception failure) {
            return Mono.error(failure);
        }
    }

    private Mono<Boolean> write(String key, ApiCredentialRecord record) {
        try {
            return redis.opsForValue().set(key, objectMapper.writeValueAsString(record), properties.apiKeyCacheTtl());
        } catch (Exception failure) {
            return Mono.error(failure);
        }
    }

    private boolean constantTimeEquals(String expected, String actual) {
        return MessageDigest.isEqual(expected.getBytes(StandardCharsets.US_ASCII),
                actual.getBytes(StandardCharsets.US_ASCII));
    }

    private String cacheKey(String keyId) {
        return "gateway:auth:key:" + keyId;
    }
}
