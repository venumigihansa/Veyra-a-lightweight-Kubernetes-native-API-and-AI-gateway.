package com.gihansa.gateway.model;

import java.util.List;
import java.util.Map;

public record GatewayConfigurationSnapshot(
        Map<String, ListenerDefinition> listenersById,
        Map<String, ServiceDefinition> servicesById,
        Map<String, UpstreamDefinition> upstreamsById,
        Map<String, List<TargetDefinition>> targetsByUpstreamId,
        Map<String, NamedAuthenticationPolicy> authenticationPoliciesById,
        Map<String, NamedTrafficPolicy> trafficPoliciesById,
        List<PolicyBinding> policyBindings,
        Map<String, EffectivePolicies> policiesByRouteId,
        List<RouteDefinition> routes) {

    public GatewayConfigurationSnapshot {
        listenersById = Map.copyOf(listenersById);
        servicesById = Map.copyOf(servicesById);
        upstreamsById = Map.copyOf(upstreamsById);
        targetsByUpstreamId = targetsByUpstreamId.entrySet().stream()
                .collect(java.util.stream.Collectors.toUnmodifiableMap(
                        Map.Entry::getKey, entry -> List.copyOf(entry.getValue())));
        authenticationPoliciesById = Map.copyOf(authenticationPoliciesById);
        trafficPoliciesById = Map.copyOf(trafficPoliciesById);
        policyBindings = List.copyOf(policyBindings);
        policiesByRouteId = Map.copyOf(policiesByRouteId);
        routes = List.copyOf(routes);
    }
}
