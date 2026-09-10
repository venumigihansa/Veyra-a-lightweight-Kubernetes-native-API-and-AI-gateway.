package com.gihansa.gateway.model;

import java.net.URI;

public record TargetDefinition(
        String id,
        String upstreamId,
        URI baseUri,
        int weight,
        boolean enabled,
        int errorStatus) {
    public TargetDefinition(String id, String upstreamId, URI baseUri, int weight, boolean enabled) {
        this(id, upstreamId, baseUri, weight, enabled, 0);
    }
}
