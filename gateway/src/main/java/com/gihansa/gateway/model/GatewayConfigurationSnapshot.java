package com.gihansa.gateway.model;

import java.util.List;
import java.util.Map;

public record GatewayConfigurationSnapshot(
        Map<String, BackendDefinition> backendsById,
        List<RouteDefinition> routes) {

    public GatewayConfigurationSnapshot {
        backendsById = Map.copyOf(backendsById);
        routes = List.copyOf(routes);
    }
}
