package com.gihansa.gateway.routing;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.Map;
import java.util.Set;

import com.gihansa.gateway.model.GatewayConfigurationSnapshot;
import com.gihansa.gateway.model.GatewayProtocol;
import com.gihansa.gateway.model.GatewayRequestContext;
import com.gihansa.gateway.model.ListenerDefinition;
import com.gihansa.gateway.model.TlsMode;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpMethod;

class ListenerResolverTest {
    private final DefaultListenerResolver resolver = new DefaultListenerResolver();

    @Test
    void matchesPortProtocolAndHostPatterns() {
        var listener = new ListenerDefinition("public", "0.0.0.0", 8080,
                Set.of(GatewayProtocol.HTTP), Set.of("api.example.com", "*.internal.example.com"),
                TlsMode.DISABLED, null);
        var snapshot = snapshot(listener);

        assertThat(resolver.resolve(context("api.example.com", 8080), snapshot)).contains(listener);
        assertThat(resolver.resolve(context("orders.internal.example.com", 8080), snapshot)).contains(listener);
        assertThat(resolver.resolve(context("example.com", 8080), snapshot)).isEmpty();
        assertThat(resolver.resolve(context("api.example.com", 9090), snapshot)).isEmpty();
    }

    private GatewayRequestContext context(String host, int port) {
        return new GatewayRequestContext(GatewayProtocol.HTTP, HttpMethod.GET, host, port, "/", null);
    }

    private GatewayConfigurationSnapshot snapshot(ListenerDefinition listener) {
        return new GatewayConfigurationSnapshot(Map.of(listener.id(), listener), Map.of(), Map.of(),
                Map.of(), Map.of(), Map.of(), List.of(), Map.of(), List.of());
    }
}
