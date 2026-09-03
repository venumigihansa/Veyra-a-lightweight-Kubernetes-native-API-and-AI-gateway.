package com.gihansa.gateway.routing;

import static org.assertj.core.api.Assertions.assertThat;

import java.net.URI;
import java.util.List;
import java.util.Set;

import com.gihansa.gateway.model.GatewayProtocol;
import com.gihansa.gateway.model.GatewayRequestContext;
import com.gihansa.gateway.model.RouteDefinition;
import com.gihansa.gateway.model.TargetDefinition;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpMethod;

class UpstreamUriResolverTest {

    @Test
    void preservesRawQueryWithoutAllowingClientAuthorityOverride() {
        var route = new RouteDefinition("orders", Set.of("public"), "orders", GatewayProtocol.HTTP,
                "/api/orders", Set.of(HttpMethod.GET), true, 100, 1024, Set.of(), Set.of(), List.of());
        var target = new TargetDefinition("orders-1", "orders",
                URI.create("http://trusted.internal:8080/orders"), 100, true);
        var request = new GatewayRequestContext(GatewayProtocol.HTTP, HttpMethod.GET, "attacker.example", 8080,
                "/api/orders//evil.example/path", "next=http%3A%2F%2Fevil.example");

        URI result = new UpstreamUriResolver().resolve(route, target, request);

        assertThat(result.getHost()).isEqualTo("trusted.internal");
        assertThat(result.getPort()).isEqualTo(8080);
        assertThat(result.getRawPath()).isEqualTo("/orders//evil.example/path");
        assertThat(result.getRawQuery()).isEqualTo("next=http%3A%2F%2Fevil.example");
    }
}
