package com.gihansa.gateway.config;

import java.net.URI;
import java.time.Duration;

import com.gihansa.gateway.model.TokenBucketPolicy;
import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties("gateway.security")
public record GatewaySecurityProperties(
        boolean enabled,
        String apiKeyHeader,
        String apiKeyPepper,
        Duration apiKeyCacheTtl,
        URI issuerUri,
        String audience,
        Duration clockSkew,
        TokenBucketPolicy globalHttpLimit,
        TokenBucketPolicy defaultClientLimit) {

    public GatewaySecurityProperties {
        apiKeyHeader = apiKeyHeader == null ? "X-API-Key" : apiKeyHeader;
        apiKeyCacheTtl = apiKeyCacheTtl == null ? Duration.ofMinutes(5) : apiKeyCacheTtl;
        audience = audience == null ? "api-gateway" : audience;
        clockSkew = clockSkew == null ? Duration.ofSeconds(60) : clockSkew;
    }
}
