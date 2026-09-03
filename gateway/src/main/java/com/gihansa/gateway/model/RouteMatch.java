package com.gihansa.gateway.model;

public record RouteMatch(
        GatewayConfigurationSnapshot snapshot,
        ListenerDefinition listener,
        RouteDefinition route,
        ServiceDefinition service,
        UpstreamDefinition upstream,
        EffectivePolicies policies) {
}
