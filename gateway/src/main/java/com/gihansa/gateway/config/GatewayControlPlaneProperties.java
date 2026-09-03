package com.gihansa.gateway.config;

import java.net.URI;
import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties("gateway.control-plane")
public record GatewayControlPlaneProperties(
        boolean enabled, URI url, Duration pollingInterval, String sharedSecret, boolean requireInitialSnapshot) {
    public GatewayControlPlaneProperties {
        url = url == null ? URI.create("http://localhost:8090") : url;
        pollingInterval = pollingInterval == null ? Duration.ofSeconds(5) : pollingInterval;
        sharedSecret = sharedSecret == null ? "" : sharedSecret;
        if (pollingInterval.isNegative() || pollingInterval.isZero())
            throw new IllegalArgumentException("pollingInterval must be positive");
    }
}
