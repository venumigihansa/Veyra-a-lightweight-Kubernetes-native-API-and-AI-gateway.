package com.gihansa.gateway.config;

import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.net.URI;
import java.time.Duration;
import java.util.List;
import java.util.Set;

import com.gihansa.gateway.model.BackendDefinition;
import com.gihansa.gateway.model.GatewayProtocol;
import com.gihansa.gateway.model.RouteDefinition;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpMethod;

class GatewayConfigurationTest {

    @Test
    void rejectsUnknownBackends() {
        GatewayProperties properties = new GatewayProperties(
                List.of(backend("known", "http://localhost:8081")),
                List.of(route("route", "missing")));

        assertThatThrownBy(() -> GatewayConfiguration.validate(properties))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("Unknown backend");
    }

    @Test
    void rejectsDuplicateAndProtocolIncompatibleConfiguration() {
        GatewayProperties duplicate = new GatewayProperties(
                List.of(backend("orders", "http://localhost:8081"),
                        backend("orders", "http://localhost:8082")),
                List.of(route("route", "orders")));
        assertThatThrownBy(() -> GatewayConfiguration.validate(duplicate))
                .hasMessageContaining("Duplicate backend id");

        GatewayProperties wrongProtocol = new GatewayProperties(
                List.of(backend("orders", "ws://localhost:8081")),
                List.of(route("route", "orders")));
        assertThatThrownBy(() -> GatewayConfiguration.validate(wrongProtocol))
                .hasMessageContaining("scheme does not match");
    }

    @Test
    void rejectsRoutesWhoseMethodsOverlapAtTheSamePriority() {
        var backend = backend("orders", "http://localhost:8081");
        var first = route("first", "orders", Set.of(HttpMethod.GET));
        var second = route("second", "orders", Set.of(HttpMethod.GET, HttpMethod.POST));

        assertThatThrownBy(() -> GatewayConfiguration.validate(
                new GatewayProperties(List.of(backend), List.of(first, second))))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("Ambiguous routes");
    }

    private BackendDefinition backend(String id, String uri) {
        return new BackendDefinition(id, URI.create(uri), Duration.ofSeconds(1), Duration.ofSeconds(2));
    }

    private RouteDefinition route(String id, String backend) {
        return route(id, backend, Set.of(HttpMethod.GET));
    }

    private RouteDefinition route(String id, String backend, Set<HttpMethod> methods) {
        return new RouteDefinition(id, GatewayProtocol.HTTP, "/api/orders", methods, backend,
                true, 100, 1024, Set.of(), Set.of(), List.of());
    }
}
