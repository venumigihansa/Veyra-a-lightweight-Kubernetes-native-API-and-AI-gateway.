package com.gihansa.gateway.routing;

import java.net.URI;

import com.gihansa.gateway.model.BackendDefinition;
import com.gihansa.gateway.model.GatewayRequestContext;
import com.gihansa.gateway.model.RouteDefinition;

public final class UpstreamUriResolver {

    public URI resolve(RouteDefinition route, BackendDefinition backend, GatewayRequestContext request) {
        String suffix = route.stripPrefix()
                ? request.rawPath().substring(trimTrailingSlash(route.pathPrefix()).length())
                : request.rawPath();
        String path = join(backend.baseUri().getRawPath(), suffix);
        String authority = backend.baseUri().getRawAuthority();
        String value = backend.baseUri().getScheme() + "://" + authority + path;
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
