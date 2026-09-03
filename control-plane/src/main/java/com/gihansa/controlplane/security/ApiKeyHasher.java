package com.gihansa.controlplane.security;

import java.nio.charset.StandardCharsets;
import java.util.Base64;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;

import com.gihansa.controlplane.config.ControlPlaneSecurityProperties;
import org.springframework.stereotype.Component;

@Component
public final class ApiKeyHasher {
    private final byte[] pepper;

    public ApiKeyHasher(ControlPlaneSecurityProperties properties) {
        if (properties.apiKeyPepper() == null || properties.apiKeyPepper().isBlank()) {
            throw new IllegalStateException("GATEWAY_API_KEY_PEPPER must be configured for the control plane");
        }
        this.pepper = properties.apiKeyPepper().getBytes(StandardCharsets.UTF_8);
    }

    public String hash(String secret) {
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(pepper, "HmacSHA256"));
            return Base64.getEncoder().encodeToString(mac.doFinal(secret.getBytes(StandardCharsets.UTF_8)));
        } catch (Exception failure) {
            throw new IllegalStateException("HMAC-SHA-256 is unavailable", failure);
        }
    }
}
