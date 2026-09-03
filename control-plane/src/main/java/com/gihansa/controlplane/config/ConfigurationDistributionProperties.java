package com.gihansa.controlplane.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties("control-plane.distribution")
public record ConfigurationDistributionProperties(String sharedSecret) {
    public ConfigurationDistributionProperties {
        sharedSecret = sharedSecret == null ? "" : sharedSecret;
    }
}
