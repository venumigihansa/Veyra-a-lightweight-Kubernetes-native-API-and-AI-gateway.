package com.gihansa.gateway.routing;

import static org.assertj.core.api.Assertions.assertThat;

import java.net.URI;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.Set;

import com.gihansa.gateway.model.EffectivePolicies;
import com.gihansa.gateway.model.GatewayConfigurationSnapshot;
import com.gihansa.gateway.model.GatewayProtocol;
import com.gihansa.gateway.model.GatewayRequestContext;
import com.gihansa.gateway.model.ListenerDefinition;
import com.gihansa.gateway.model.LoadBalancingAlgorithm;
import com.gihansa.gateway.model.RouteDefinition;
import com.gihansa.gateway.model.ServiceDefinition;
import com.gihansa.gateway.model.TargetDefinition;
import com.gihansa.gateway.model.TlsMode;
import com.gihansa.gateway.model.UpstreamDefinition;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpMethod;

class DefaultRouteResolverTest {
    private final ListenerDefinition listener = new ListenerDefinition("public", "0.0.0.0", 8080,
            Set.of(GatewayProtocol.HTTP), Set.of("*"), TlsMode.DISABLED, null);

    @Test
    void choosesLongestMatchingPrefix() {
        var snapshot = snapshot(List.of(route("orders", "/api/orders", 100), route("general", "/api", 100)));
        var result = new DefaultRouteResolver().resolve(context(HttpMethod.GET, "/api/orders/42"), listener, snapshot);

        assertThat(result).isPresent();
        assertThat(result.orElseThrow().route().id()).isEqualTo("orders");
        assertThat(result.orElseThrow().service().id()).isEqualTo("orders");
    }

    @Test
    void respectsSegmentBoundariesMethodProtocolAndListener() {
        var snapshot = snapshot(List.of(route("orders", "/api/orders", 100)));
        var resolver = new DefaultRouteResolver();

        assertThat(resolver.resolve(context(HttpMethod.GET, "/api/orders-archive"), listener, snapshot)).isEmpty();
        assertThat(resolver.resolve(context(HttpMethod.DELETE, "/api/orders/42"), listener, snapshot)).isEmpty();
        assertThat(resolver.resolve(new GatewayRequestContext(GatewayProtocol.WEBSOCKET, HttpMethod.GET,
                "localhost", 8080, "/api/orders/42", null), listener, snapshot)).isEmpty();
    }

    @Test
    void usesPreSortedExplicitPriority() {
        var snapshot = snapshot(List.of(route("high", "/api", 200), route("specific", "/api/orders", 100)));

        assertThat(new DefaultRouteResolver().resolve(context(HttpMethod.GET, "/api/orders/42"), listener, snapshot))
                .get().extracting(value -> value.route().id()).isEqualTo("high");
    }

    private GatewayConfigurationSnapshot snapshot(List<RouteDefinition> routes) {
        var service = new ServiceDefinition("orders", "orders", Duration.ofSeconds(1), Duration.ofSeconds(2));
        var upstream = new UpstreamDefinition("orders", LoadBalancingAlgorithm.WEIGHTED_ROUND_ROBIN);
        var target = new TargetDefinition("orders-1", "orders", URI.create("http://localhost:8081/orders"),
                100, true);
        var policies = routes.stream().collect(java.util.stream.Collectors.toMap(
                RouteDefinition::id, ignored -> new EffectivePolicies(null, null)));
        return new GatewayConfigurationSnapshot(Map.of("public", listener), Map.of("orders", service),
                Map.of("orders", upstream), Map.of("orders", List.of(target)), Map.of(), Map.of(), List.of(),
                policies, routes);
    }

    private RouteDefinition route(String id, String path, int priority) {
        return new RouteDefinition(id, Set.of("public"), "orders", GatewayProtocol.HTTP, path,
                Set.of(HttpMethod.GET), true, priority, 1024, Set.of("content-type"),
                Set.of("content-type"), List.of());
    }

    private GatewayRequestContext context(HttpMethod method, String path) {
        return new GatewayRequestContext(GatewayProtocol.HTTP, method, "localhost", 8080, path, null);
    }
}
