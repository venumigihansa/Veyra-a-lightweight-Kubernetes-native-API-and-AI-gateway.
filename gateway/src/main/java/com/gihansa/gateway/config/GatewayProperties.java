package com.gihansa.gateway.config;

import java.util.List;

import com.gihansa.gateway.model.BackendDefinition;
import com.gihansa.gateway.model.RouteDefinition;
import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties("gateway")
public record GatewayProperties(
        List<BackendDefinition> backends,
        List<RouteDefinition> routes) {

    public GatewayProperties {
        backends = backends == null ? List.of() : List.copyOf(backends);
        routes = routes == null ? List.of() : List.copyOf(routes);
    }
}
