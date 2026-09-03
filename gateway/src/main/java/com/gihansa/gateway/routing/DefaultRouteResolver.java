package com.gihansa.gateway.routing;

import java.util.Optional;

import com.gihansa.gateway.model.GatewayConfigurationSnapshot;
import com.gihansa.gateway.model.GatewayProtocol;
import com.gihansa.gateway.model.GatewayRequestContext;
import com.gihansa.gateway.model.ListenerDefinition;
import com.gihansa.gateway.model.RouteMatch;
import com.gihansa.gateway.model.RouteDefinition;

public final class DefaultRouteResolver implements RouteResolver {
    @Override
    public Optional<RouteMatch> resolve(GatewayRequestContext request, ListenerDefinition listener,
                                        GatewayConfigurationSnapshot snapshot) {
        return snapshot.routes().stream()
                .filter(route -> route.listenerIds().contains(listener.id()))
                .filter(route -> matches(route, request))
                .findFirst()
                .map(route -> resolve(route, listener, snapshot));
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

    private RouteMatch resolve(RouteDefinition route, ListenerDefinition listener,
                               GatewayConfigurationSnapshot snapshot) {
        var service = snapshot.servicesById().get(route.serviceId());
        var upstream = snapshot.upstreamsById().get(service.upstreamId());
        return new RouteMatch(snapshot, listener, route, service, upstream,
                snapshot.policiesByRouteId().get(route.id()));
    }

    private static String trimTrailingSlash(String value) {
        return value.length() > 1 && value.endsWith("/") ? value.substring(0, value.length() - 1) : value;
    }
}
