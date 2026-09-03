package com.gihansa.gateway.model;

import java.net.URI;

public record ProxyRequest(
        RouteMatch routeMatch,
        TargetDefinition target,
        URI upstreamUri,
        ClientIdentity identity) {
}
