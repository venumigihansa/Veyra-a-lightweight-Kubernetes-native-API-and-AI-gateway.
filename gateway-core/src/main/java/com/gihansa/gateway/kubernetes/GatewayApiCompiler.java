package com.gihansa.gateway.kubernetes;

import java.net.URI;
import java.time.Duration;
import java.util.*;
import com.gihansa.gateway.model.*;

/** Maps already validated Gateway API decisions to the proxy's existing policy/proxy contracts. */
public final class GatewayApiCompiler {
    public GatewayConfigurationSnapshot compile(GatewayApiConfiguration config) {
        Map<String, ListenerDefinition> listeners = new LinkedHashMap<>();
        Map<String, ServiceDefinition> services = new LinkedHashMap<>();
        Map<String, UpstreamDefinition> upstreams = new LinkedHashMap<>();
        Map<String, List<TargetDefinition>> targets = new LinkedHashMap<>();
        Map<String, EffectivePolicies> policies = new LinkedHashMap<>();
        List<RouteDefinition> routes = new ArrayList<>();
        for (var listener : config.listeners()) {
            if (!Set.of("HTTP", "HTTPS").contains(listener.protocol()))
                throw new IllegalArgumentException("Unsupported listener protocol");
            if (listener.containerPort() < 1024 || listener.containerPort() > 65535)
                throw new IllegalArgumentException("Listener must use an unprivileged port");
            listeners.put(listener.name(), new ListenerDefinition(listener.name(), "0.0.0.0",
                    listener.containerPort(), Set.of(GatewayProtocol.HTTP, GatewayProtocol.WEBSOCKET),
                    Set.of(listener.hostname() == null ? "*" : listener.hostname()),
                    TlsMode.DISABLED, null));
        }
        for (var rule : config.rules()) {
            if (!listeners.containsKey(rule.listener()) || !rule.path().startsWith("/"))
                throw new IllegalArgumentException("Invalid route listener/path");
            services.put(rule.id(), new ServiceDefinition(rule.id(), rule.id(), Duration.ofSeconds(2), Duration.ofSeconds(30)));
            upstreams.put(rule.id(), new UpstreamDefinition(rule.id(), LoadBalancingAlgorithm.WEIGHTED_ROUND_ROBIN));
            var values = rule.backends().stream().map(backend -> {
                URI uri = URI.create(backend.uri());
                if (!Set.of("http", "https").contains(uri.getScheme()) || uri.getHost() == null
                        || uri.getUserInfo() != null || uri.getRawQuery() != null || uri.getRawFragment() != null
                        || backend.weight() < 0)
                    throw new IllegalArgumentException("Invalid backend");
                return new TargetDefinition(rule.id() + "/" + backend.id(), rule.id(), uri, backend.weight(), true, backend.errorStatus());
            }).toList();
            targets.put(rule.id(), values);
            policies.put(rule.id(), new EffectivePolicies(rule.authentication(), rule.traffic()));
            routes.add(new RouteDefinition(rule.id(), Set.of(rule.listener()), rule.id(), GatewayProtocol.HTTP,
                    rule.path(), rule.method() == null ? Set.of() : Set.of(org.springframework.http.HttpMethod.valueOf(rule.method())),
                    false, 0, 1048576, Set.of("*"), Set.of("*"), List.of(), rule));
        }
        return new GatewayConfigurationSnapshot(listeners, services, upstreams, targets,
                Map.of(), Map.of(), List.of(), policies, routes);
    }
}
