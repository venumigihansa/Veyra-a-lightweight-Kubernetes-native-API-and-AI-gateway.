package com.gihansa.gateway.model;

import java.net.URI;

public record TargetDefinition(
        String id,
        String upstreamId,
        URI baseUri,
        int weight,
        boolean enabled) {
}
