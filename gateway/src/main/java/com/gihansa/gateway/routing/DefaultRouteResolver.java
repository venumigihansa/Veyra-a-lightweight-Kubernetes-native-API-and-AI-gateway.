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
                .sorted((a, b) -> compare(a, b, request))
                .findFirst()
                .map(route -> resolve(route, listener, snapshot));
    }

    private boolean matches(RouteDefinition route, GatewayRequestContext request) {
        var rule = route.apiRule();
        if (rule != null) {
            if (!rule.hostnames().isEmpty() && rule.hostnames().stream().noneMatch(h -> hostMatches(h, request.host()))) return false;
            if (rule.method() != null && !rule.method().equals(request.method().name())) return false;
            if (!rule.headers().entrySet().stream().allMatch(e -> e.getValue().equals(request.headers().get(e.getKey())))) return false;
            if (!rule.queryParams().entrySet().stream().allMatch(e -> e.getValue().equals(request.queryParams().get(e.getKey())))) return false;
            if ("Exact".equals(rule.pathType())) return request.rawPath().equals(rule.path());
            String prefix = trimTrailingSlash(rule.path());
            return "/".equals(prefix) || request.rawPath().equals(prefix) || request.rawPath().startsWith(prefix + "/");
        }
        if (route.protocol() != request.protocol()) {
            return false;
        }
        if (route.protocol() == GatewayProtocol.HTTP && !route.methods().contains(request.method())) {
            return false;
        }
        String prefix = trimTrailingSlash(route.pathPrefix());
        return request.rawPath().equals(prefix) || request.rawPath().startsWith(prefix + "/");
    }

    private static boolean hostMatches(String pattern, String host) {
        if (host == null) return false;
        pattern = pattern.toLowerCase(java.util.Locale.ROOT); host = host.toLowerCase(java.util.Locale.ROOT);
        return pattern.equals(host) || pattern.startsWith("*.") && host.endsWith(pattern.substring(1)) && host.length() > pattern.length() - 1;
    }
    private static int hostnameSpecificity(RouteDefinition route, GatewayRequestContext request) {
        return route.apiRule().hostnames().stream().filter(h -> hostMatches(h, request.host()))
                .mapToInt(h -> h.startsWith("*.") ? h.length() : 10000 + h.length()).max().orElse(0);
    }
    private static int compare(RouteDefinition a, RouteDefinition b, GatewayRequestContext request) {
        if (a.apiRule() == null || b.apiRule() == null) return 0; // standalone compiler has already ordered routes
        var x = a.apiRule(); var y = b.apiRule();
        int value = Integer.compare(hostnameSpecificity(b, request), hostnameSpecificity(a, request));
        if (value == 0) value = Boolean.compare("Exact".equals(y.pathType()), "Exact".equals(x.pathType()));
        if (value == 0) value = Integer.compare(trimTrailingSlash(y.path()).length(), trimTrailingSlash(x.path()).length());
        if (value == 0) value = Boolean.compare(y.method() != null, x.method() != null);
        if (value == 0) value = Integer.compare(y.headers().size(), x.headers().size());
        if (value == 0) value = Integer.compare(y.queryParams().size(), x.queryParams().size());
        if (value == 0) value = x.createdAt().compareTo(y.createdAt());
        if (value == 0) value = x.resourceName().compareTo(y.resourceName());
        if (value == 0) value = Integer.compare(x.ruleIndex(), y.ruleIndex());
        return value;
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
