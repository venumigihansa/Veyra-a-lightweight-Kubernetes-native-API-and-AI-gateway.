package com.gihansa.gateway.routing;

import java.net.URI;

import com.gihansa.gateway.model.GatewayRequestContext;
import com.gihansa.gateway.model.RouteDefinition;
import com.gihansa.gateway.model.TargetDefinition;

public final class UpstreamUriResolver {

    public URI resolve(RouteDefinition route, TargetDefinition target, GatewayRequestContext request) {
        String suffix = route.stripPrefix()
                ? request.rawPath().substring(trimTrailingSlash(route.pathPrefix()).length())
                : request.rawPath();
        String path = join(target.baseUri().getRawPath(), suffix);
        if (route.apiRule() != null) {
            for (var filter : route.apiRule().filters()) if (filter.has("urlRewrite"))
                path = com.gihansa.gateway.proxy.GatewayApiFilters.rewritePath(route, path, filter.path("urlRewrite").path("path"));
        }
        String authority = target.baseUri().getRawAuthority();
        String scheme = target.baseUri().getScheme();
        if (route.apiRule() != null && request.protocol() == com.gihansa.gateway.model.GatewayProtocol.WEBSOCKET)
            scheme = "https".equals(scheme) ? "wss" : "ws";
        String value = scheme + "://" + authority + path;
        if (request.rawQuery() != null && !request.rawQuery().isBlank()) {
            value += "?" + request.rawQuery();
        }
        return URI.create(value);
    }

    private static String join(String base, String suffix) {
        String left = base == null || base.isBlank() ? "" : base;
        String right = suffix == null || suffix.isBlank() ? "" : suffix;
        if (left.isEmpty() && right.isEmpty()) {
            return "/";
        }
        if (!left.startsWith("/")) {
            left = "/" + left;
        }
        if (left.endsWith("/") && right.startsWith("/")) {
            return left.substring(0, left.length() - 1) + right;
        }
        if (!left.endsWith("/") && !right.isEmpty() && !right.startsWith("/")) {
            return left + "/" + right;
        }
        return left + right;
    }

    private static String trimTrailingSlash(String value) {
        return value.length() > 1 && value.endsWith("/") ? value.substring(0, value.length() - 1) : value;
    }
}
