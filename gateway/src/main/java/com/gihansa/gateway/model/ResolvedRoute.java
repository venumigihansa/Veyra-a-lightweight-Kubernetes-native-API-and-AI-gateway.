package com.gihansa.gateway.model;

import java.net.URI;

public record ResolvedRoute(
        RouteDefinition route,
        BackendDefinition backend,
        URI upstreamUri) {
}
