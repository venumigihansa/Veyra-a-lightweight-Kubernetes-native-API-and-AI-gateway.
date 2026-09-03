package com.gihansa.gateway.proxy;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.Set;

import org.junit.jupiter.api.Test;
import org.springframework.http.HttpHeaders;

class ProxyHeadersTest {
    @Test
    void stripsCredentialsForgedIdentityAndConnectionOptions() {
        HttpHeaders source = new HttpHeaders();
        source.set("Authorization", "Bearer secret");
        source.set("X-Api-Key", "secret");
        source.set("X-Authenticated-Client-Id", "forged");
        source.set(HttpHeaders.CONNECTION, "X-Remove-Me");
        source.set("X-Remove-Me", "connection-specific");
        source.set("X-Safe", "forwarded");
        HttpHeaders target = new HttpHeaders();

        ProxyHeaders.copyAllowed(source, target, Set.of("authorization", "x-api-key",
                "x-authenticated-client-id", "x-remove-me", "x-safe"));

        assertThat(target.headerNames()).containsExactly("X-Safe");
        assertThat(target.getFirst("X-Safe")).isEqualTo("forwarded");
    }
}
