package com.gihansa.gateway.routing;

import static org.assertj.core.api.Assertions.assertThat;

import java.net.URI;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.Set;

import com.gihansa.gateway.model.BackendDefinition;
import com.gihansa.gateway.model.GatewayConfigurationSnapshot;
import com.gihansa.gateway.model.GatewayProtocol;
import com.gihansa.gateway.model.GatewayRequestContext;
import com.gihansa.gateway.model.RouteDefinition;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpMethod;

class DefaultRouteResolverTest {

    private final BackendDefinition backend = new BackendDefinition(
            "orders", URI.create("http://localhost:8081/orders"), Duration.ofSeconds(1), Duration.ofSeconds(2));

    @Test
    void choosesLongestMatchingPrefixAndPreservesRawQuery() {
        RouteDefinition general = route("general", "/api", 100);
        RouteDefinition orders = route("orders", "/api/orders", 100);
        DefaultRouteResolver resolver = resolver(List.of(orders, general));

        var result = resolver.resolve(new GatewayRequestContext(
                GatewayProtocol.HTTP, HttpMethod.GET, "/api/orders/42", "expand=a%2Fb"));

        assertThat(result).isPresent();
        assertThat(result.orElseThrow().route().id()).isEqualTo("orders");
        assertThat(result.orElseThrow().upstreamUri().toASCIIString())
                .isEqualTo("http://localhost:8081/orders/42?expand=a%2Fb");
    }

    @Test
    void respectsSegmentBoundariesMethodAndProtocol() {
        DefaultRouteResolver resolver = resolver(List.of(route("orders", "/api/orders", 100)));

        assertThat(resolver.resolve(context(HttpMethod.GET, "/api/orders-archive"))).isEmpty();
        assertThat(resolver.resolve(context(HttpMethod.DELETE, "/api/orders/42"))).isEmpty();
        assertThat(resolver.resolve(new GatewayRequestContext(
                GatewayProtocol.WEBSOCKET, HttpMethod.GET, "/api/orders/42", null))).isEmpty();
    }

    @Test
    void usesPreSortedExplicitPriority() {
        RouteDefinition high = route("high", "/api", 200);
        RouteDefinition specific = route("specific", "/api/orders", 100);
        DefaultRouteResolver resolver = resolver(List.of(high, specific));

        assertThat(resolver.resolve(context(HttpMethod.GET, "/api/orders/42")))
                .get().extracting(value -> value.route().id()).isEqualTo("high");
    }

    private DefaultRouteResolver resolver(List<RouteDefinition> routes) {
        List<RouteDefinition> ordered = routes.stream()
                .sorted(java.util.Comparator.comparingInt(RouteDefinition::priority).reversed()
                        .thenComparing(java.util.Comparator.comparingInt(
                                (RouteDefinition route) -> route.pathPrefix().length()).reversed()))
                .toList();
        return new DefaultRouteResolver(
                new GatewayConfigurationSnapshot(Map.of("orders", backend), ordered),
                new UpstreamUriResolver());
    }

    private RouteDefinition route(String id, String path, int priority) {
        return new RouteDefinition(id, GatewayProtocol.HTTP, path, Set.of(HttpMethod.GET), "orders",
                true, priority, 1024, Set.of("content-type"), Set.of("content-type"), List.of());
    }

    private GatewayRequestContext context(HttpMethod method, String path) {
        return new GatewayRequestContext(GatewayProtocol.HTTP, method, path, null);
    }
}
