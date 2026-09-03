package com.gihansa.controlplane.config;

import java.net.URI;
import java.time.Duration;

import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties("control-plane.security")
public record ControlPlaneSecurityProperties(
        boolean enabled,
        URI issuerUri,
        String audience,
        Duration clockSkew,
        String sessionCookieName,
        boolean sessionCookieSecure,
        String apiKeyPepper) {

    public ControlPlaneSecurityProperties {
        audience = audience == null ? "api-gateway" : audience;
        clockSkew = clockSkew == null ? Duration.ofSeconds(60) : clockSkew;
        sessionCookieName = sessionCookieName == null ? "CONTROL_PLANE_SESSION" : sessionCookieName;
    }
}
