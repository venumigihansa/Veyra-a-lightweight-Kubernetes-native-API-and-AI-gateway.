package com.gihansa.gateway.routing;

import java.util.Optional;

import com.gihansa.gateway.model.BackendDefinition;
import com.gihansa.gateway.model.GatewayConfigurationSnapshot;
import com.gihansa.gateway.model.GatewayProtocol;
import com.gihansa.gateway.model.GatewayRequestContext;
import com.gihansa.gateway.model.ResolvedRoute;
import com.gihansa.gateway.model.RouteDefinition;

public final class DefaultRouteResolver implements RouteResolver {
    private final GatewayConfigurationSnapshot snapshot;
    private final UpstreamUriResolver uriResolver;

    public DefaultRouteResolver(GatewayConfigurationSnapshot snapshot, UpstreamUriResolver uriResolver) {
        this.snapshot = snapshot;
        this.uriResolver = uriResolver;
    }

    @Override
    public Optional<ResolvedRoute> resolve(GatewayRequestContext request) {
        return snapshot.routes().stream()
                .filter(route -> matches(route, request))
                .findFirst()
                .map(route -> resolve(route, request));
    }

    private boolean matches(RouteDefinition route, GatewayRequestContext request) {
        if (route.protocol() != request.protocol()) {
            return false;
        }
        if (route.protocol() == GatewayProtocol.HTTP && !route.methods().contains(request.method())) {
            return false;
        }
        String prefix = trimTrailingSlash(route.pathPrefix());
        return request.rawPath().equals(prefix) || request.rawPath().startsWith(prefix + "/");
    }

    private ResolvedRoute resolve(RouteDefinition route, GatewayRequestContext request) {
        BackendDefinition backend = snapshot.backendsById().get(route.backendId());
        return new ResolvedRoute(route, backend, uriResolver.resolve(route, backend, request));
    }

    private static String trimTrailingSlash(String value) {
        return value.length() > 1 && value.endsWith("/") ? value.substring(0, value.length() - 1) : value;
    }
}
