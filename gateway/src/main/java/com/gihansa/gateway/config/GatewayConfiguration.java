package com.gihansa.gateway.config;

import java.net.URI;
import java.time.Duration;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import com.gihansa.gateway.model.BackendDefinition;
import com.gihansa.gateway.model.GatewayConfigurationSnapshot;
import com.gihansa.gateway.model.GatewayProtocol;
import com.gihansa.gateway.model.RouteDefinition;
import com.gihansa.gateway.model.AuthenticationMode;
import com.gihansa.gateway.model.TokenBucketPolicy;
import com.gihansa.gateway.routing.DefaultRouteResolver;
import com.gihansa.gateway.routing.RouteResolver;
import com.gihansa.gateway.routing.UpstreamUriResolver;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
public class GatewayConfiguration {

    @Bean
    GatewayConfigurationSnapshot gatewayConfigurationSnapshot(GatewayProperties properties) {
        validate(properties);
        Map<String, BackendDefinition> backends = new HashMap<>();
        properties.backends().forEach(backend -> backends.put(backend.id(), backend));
        List<RouteDefinition> orderedRoutes = properties.routes().stream()
                .sorted(Comparator.comparingInt(RouteDefinition::priority).reversed()
                        .thenComparing(Comparator.comparingInt(
                                (RouteDefinition route) -> route.pathPrefix().length()).reversed()))
                .toList();
        return new GatewayConfigurationSnapshot(backends, orderedRoutes);
    }

    @Bean
    UpstreamUriResolver upstreamUriResolver() {
        return new UpstreamUriResolver();
    }

    @Bean
    RouteResolver routeResolver(GatewayConfigurationSnapshot snapshot, UpstreamUriResolver uriResolver) {
        return new DefaultRouteResolver(snapshot, uriResolver);
    }

    static void validate(GatewayProperties properties) {
        if (properties.backends().isEmpty()) {
            throw new IllegalStateException("At least one backend must be configured");
        }
        if (properties.routes().isEmpty()) {
            throw new IllegalStateException("At least one route must be configured");
        }

        Set<String> backendIds = new HashSet<>();
        for (BackendDefinition backend : properties.backends()) {
            requireText(backend.id(), "Backend id");
            if (!backendIds.add(backend.id())) {
                throw new IllegalStateException("Duplicate backend id: " + backend.id());
            }
            validateBackend(backend);
        }

        Set<String> routeIds = new HashSet<>();
        Set<String> matchKeys = new HashSet<>();
        for (RouteDefinition route : properties.routes()) {
            requireText(route.id(), "Route id");
            if (!routeIds.add(route.id())) {
                throw new IllegalStateException("Duplicate route id: " + route.id());
            }
            if (route.protocol() == null) {
                throw new IllegalStateException("Protocol is required for route " + route.id());
            }
            if (route.pathPrefix() == null || !route.pathPrefix().startsWith("/")) {
                throw new IllegalStateException("Route path must start with /: " + route.id());
            }
            if (!backendIds.contains(route.backendId())) {
                throw new IllegalStateException("Unknown backend " + route.backendId() + " for route " + route.id());
            }
            if (route.protocol() == GatewayProtocol.HTTP && route.methods().isEmpty()) {
                throw new IllegalStateException("HTTP route must declare methods: " + route.id());
            }
            if (route.maxRequestBytes() <= 0) {
                throw new IllegalStateException("maxRequestBytes must be positive: " + route.id());
            }
            BackendDefinition backend = properties.backends().stream()
                    .filter(candidate -> candidate.id().equals(route.backendId()))
                    .findFirst().orElseThrow();
            validateScheme(route, backend.baseUri());
            String matchKey = route.protocol() + "|" + route.methods() + "|" + route.pathPrefix()
                    + "|" + route.priority();
            if (!matchKeys.add(matchKey)) {
                throw new IllegalStateException("Ambiguous route: " + route.id());
            }
            validatePolicies(route);
        }
        rejectOverlappingRoutes(properties.routes());
    }

    private static void validatePolicies(RouteDefinition route) {
        if (route.authentication().mode() == AuthenticationMode.PUBLIC
                && !route.authentication().requiredScopes().isEmpty()) {
            throw new IllegalStateException("Public route cannot require scopes: " + route.id());
        }
        if (route.authentication().requiredScopes().stream().anyMatch(scope -> scope == null || scope.isBlank())) {
            throw new IllegalStateException("Route scopes cannot be blank: " + route.id());
        }
        validateBucket(route.traffic().requests(), "request limit", route.id());
        var webSocket = route.traffic().webSocket();
        validateBucket(webSocket.establishments(), "WebSocket establishment limit", route.id());
        validateBucket(webSocket.messages(), "WebSocket message limit", route.id());
        if (webSocket.concurrentConnections() < 0) {
            throw new IllegalStateException("WebSocket connection limit cannot be negative: " + route.id());
        }
        if (webSocket.concurrentConnections() > 0
                && (webSocket.heartbeatInterval().isZero() || webSocket.heartbeatInterval().isNegative()
                || webSocket.leaseDuration().compareTo(webSocket.heartbeatInterval()) <= 0)) {
            throw new IllegalStateException("WebSocket lease must be longer than its heartbeat: " + route.id());
        }
    }

    private static void validateBucket(TokenBucketPolicy policy, String label, String routeId) {
        if (policy != null && !policy.enabled()) {
            throw new IllegalStateException(label + " must use positive capacity, refill and period: " + routeId);
        }
    }

    private static void rejectOverlappingRoutes(List<RouteDefinition> routes) {
        for (int left = 0; left < routes.size(); left++) {
            for (int right = left + 1; right < routes.size(); right++) {
                RouteDefinition first = routes.get(left);
                RouteDefinition second = routes.get(right);
                if (first.protocol() != second.protocol() || first.priority() != second.priority()
                        || !first.pathPrefix().equals(second.pathPrefix())) {
                    continue;
                }
                boolean overlap = first.protocol() == GatewayProtocol.WEBSOCKET
                        || first.methods().stream().anyMatch(second.methods()::contains);
                if (overlap) {
                    throw new IllegalStateException("Ambiguous routes: " + first.id() + " and " + second.id());
                }
            }
        }
    }

    private static void validateBackend(BackendDefinition backend) {
        URI uri = backend.baseUri();
        if (uri == null || !uri.isAbsolute() || uri.getHost() == null) {
            throw new IllegalStateException("Backend must use an absolute URI: " + backend.id());
        }
        if (uri.getRawQuery() != null || uri.getRawFragment() != null || uri.getUserInfo() != null) {
            throw new IllegalStateException("Backend URI cannot contain user info, query, or fragment: " + backend.id());
        }
        positive(backend.connectTimeout(), "connectTimeout", backend.id());
        positive(backend.responseTimeout(), "responseTimeout", backend.id());
    }

    private static void validateScheme(RouteDefinition route, URI uri) {
        Set<String> allowed = route.protocol() == GatewayProtocol.HTTP
                ? Set.of("http", "https") : Set.of("ws", "wss");
        if (!allowed.contains(uri.getScheme().toLowerCase())) {
            throw new IllegalStateException("Backend scheme does not match route protocol: " + route.id());
        }
    }

    private static void positive(Duration duration, String name, String id) {
        if (duration == null || duration.isZero() || duration.isNegative()) {
            throw new IllegalStateException(name + " must be positive for backend " + id);
        }
    }

    private static void requireText(String value, String label) {
        if (value == null || value.isBlank()) {
            throw new IllegalStateException(label + " is required");
        }
    }
}
