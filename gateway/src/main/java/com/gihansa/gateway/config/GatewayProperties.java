package com.gihansa.gateway.config;

import java.net.URI;
import java.time.Duration;
import java.util.List;
import java.util.Set;

import com.gihansa.gateway.model.AuthenticationMode;
import com.gihansa.gateway.model.GatewayProtocol;
import com.gihansa.gateway.model.LoadBalancingAlgorithm;
import com.gihansa.gateway.model.PolicyScope;
import com.gihansa.gateway.model.PolicyType;
import com.gihansa.gateway.model.TlsMode;
import com.gihansa.gateway.model.TokenBucketPolicy;
import com.gihansa.gateway.model.WebSocketLimitPolicy;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.http.HttpMethod;

@ConfigurationProperties("gateway")
public record GatewayProperties(
        List<Listener> listeners,
        List<Service> services,
        List<Upstream> upstreams,
        List<Target> targets,
        List<Route> routes,
        List<Authentication> authenticationPolicies,
        List<Traffic> trafficPolicies,
        List<Binding> policyBindings) {

    public GatewayProperties {
        listeners = copy(listeners);
        services = copy(services);
        upstreams = copy(upstreams);
        targets = copy(targets);
        routes = copy(routes);
        authenticationPolicies = copy(authenticationPolicies);
        trafficPolicies = copy(trafficPolicies);
        policyBindings = copy(policyBindings);
    }

    private static <T> List<T> copy(List<T> values) {
        return values == null ? List.of() : List.copyOf(values);
    }

    public record Listener(String id, String bindAddress, int port, Set<GatewayProtocol> protocols,
                           Set<String> hostnames, TlsMode tlsMode) {
    }

    public record Service(String id, String upstreamId, Duration connectTimeout, Duration responseTimeout) {
    }

    public record Upstream(String id, LoadBalancingAlgorithm algorithm) {
    }

    public record Target(String id, String upstreamId, URI baseUri, int weight, boolean enabled) {
    }

    public record Route(String id, Set<String> listenerIds, String serviceId, GatewayProtocol protocol,
                        String pathPrefix, Set<HttpMethod> methods, boolean stripPrefix, int priority,
                        long maxRequestBytes, Set<String> requestHeaders, Set<String> responseHeaders,
                        List<String> subprotocols) {
    }

    public record Authentication(String id, AuthenticationMode mode, Set<String> requiredScopes) {
    }

    public record Traffic(String id, TokenBucketPolicy requests, WebSocketLimitPolicy webSocket) {
    }

    public record Binding(String id, PolicyType policyType, String policyId, PolicyScope scope,
                          String resourceId, int order, boolean enabled) {
    }
}
