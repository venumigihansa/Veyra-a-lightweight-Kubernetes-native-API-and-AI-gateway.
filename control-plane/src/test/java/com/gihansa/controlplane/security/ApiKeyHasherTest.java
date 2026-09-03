package com.gihansa.controlplane.security;

import static org.assertj.core.api.Assertions.assertThat;

import com.gihansa.controlplane.config.ControlPlaneSecurityProperties;
import org.junit.jupiter.api.Test;

class ApiKeyHasherTest {
    @Test
    void producesTheGatewayCompatibleHmac() {
        var properties = new ControlPlaneSecurityProperties(
                false, null, null, null, null, false, "test-pepper");
        var hasher = new ApiKeyHasher(properties);

        assertThat(hasher.hash("secret-value"))
                .isEqualTo("7w9R7Gu1pSW2fhP8XzjsG7JRimZu0FsDUmG2nXn5Aag=");
    }
}
