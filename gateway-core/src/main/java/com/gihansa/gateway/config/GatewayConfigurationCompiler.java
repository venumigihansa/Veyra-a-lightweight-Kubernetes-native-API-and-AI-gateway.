package com.gihansa.gateway.config;

import java.net.URI;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;

import com.gihansa.gateway.model.AuthenticationMode;
import com.gihansa.gateway.model.AuthenticationPolicy;
import com.gihansa.gateway.model.EffectivePolicies;
import com.gihansa.gateway.model.GatewayConfigurationSnapshot;
import com.gihansa.gateway.model.GatewayProtocol;
import com.gihansa.gateway.model.ListenerDefinition;
import com.gihansa.gateway.model.LoadBalancingAlgorithm;
import com.gihansa.gateway.model.NamedAuthenticationPolicy;
import com.gihansa.gateway.model.NamedTrafficPolicy;
import com.gihansa.gateway.model.PolicyBinding;
import com.gihansa.gateway.model.PolicyScope;
import com.gihansa.gateway.model.PolicyType;
import com.gihansa.gateway.model.RouteDefinition;
import com.gihansa.gateway.model.ServiceDefinition;
import com.gihansa.gateway.model.TargetDefinition;
import com.gihansa.gateway.model.TlsMode;
import com.gihansa.gateway.model.TokenBucketPolicy;
import com.gihansa.gateway.model.TrafficPolicy;
import com.gihansa.gateway.model.UpstreamDefinition;

public final class GatewayConfigurationCompiler {

    public GatewayConfigurationSnapshot compile(GatewayProperties properties) {
        requireNonEmpty(properties.listeners(), "listener");
        requireNonEmpty(properties.services(), "service");
        requireNonEmpty(properties.upstreams(), "upstream");
        requireNonEmpty(properties.targets(), "target");
        requireNonEmpty(properties.routes(), "route");

        Map<String, ListenerDefinition> listeners = unique(properties.listeners(), GatewayProperties.Listener::id,
                value -> new ListenerDefinition(value.id(), defaultText(value.bindAddress(), "0.0.0.0"), value.port(),
                        value.protocols(), value.hostnames(), value.tlsMode(), null), "listener");
        listeners.values().forEach(this::validateListener);
        validateListenerConflicts(listeners.values().stream().toList());

        Map<String, UpstreamDefinition> upstreams = unique(properties.upstreams(), GatewayProperties.Upstream::id,
                value -> new UpstreamDefinition(value.id(), value.algorithm()), "upstream");
        upstreams.values().forEach(this::validateUpstream);

        Map<String, ServiceDefinition> services = unique(properties.services(), GatewayProperties.Service::id,
                value -> new ServiceDefinition(value.id(), value.upstreamId(), value.connectTimeout(),
                        value.responseTimeout()), "service");
        services.values().forEach(service -> validateService(service, upstreams));

        Map<String, TargetDefinition> targets = unique(properties.targets(), GatewayProperties.Target::id,
                value -> new TargetDefinition(value.id(), value.upstreamId(), value.baseUri(), value.weight(),
                        value.enabled()), "target");
        targets.values().forEach(target -> validateTarget(target, upstreams));
        Map<String, List<TargetDefinition>> targetsByUpstream = groupTargets(targets.values(), upstreams);

        List<RouteDefinition> routes = properties.routes().stream().map(value -> new RouteDefinition(
                        value.id(), value.listenerIds(), value.serviceId(), value.protocol(), value.pathPrefix(),
                        value.methods(), value.stripPrefix(), value.priority(), value.maxRequestBytes(),
                        value.requestHeaders(), value.responseHeaders(), value.subprotocols()))
                .sorted(Comparator.comparingInt(RouteDefinition::priority).reversed()
                        .thenComparing(Comparator.comparingInt(
                                (RouteDefinition route) -> route.pathPrefix().length()).reversed())
                        .thenComparing(RouteDefinition::id))
                .toList();
        validateRoutes(routes, listeners, services, upstreams, targetsByUpstream);

        Map<String, NamedAuthenticationPolicy> authentication = authenticationPolicies(properties);
        Map<String, NamedTrafficPolicy> traffic = trafficPolicies(properties);
        List<PolicyBinding> bindings = bindings(properties, services, routes, authentication, traffic);
        Map<String, EffectivePolicies> effective = compileEffectivePolicies(routes, authentication, traffic, bindings);

        return new GatewayConfigurationSnapshot(listeners, services, upstreams, targetsByUpstream,
                authentication, traffic, bindings, effective, routes);
    }

    private Map<String, NamedAuthenticationPolicy> authenticationPolicies(GatewayProperties properties) {
        return unique(properties.authenticationPolicies(), GatewayProperties.Authentication::id, value -> {
            AuthenticationPolicy policy = new AuthenticationPolicy(value.mode(), value.requiredScopes());
            if (policy.mode() == AuthenticationMode.PUBLIC && !policy.requiredScopes().isEmpty()) {
                throw invalid("Public authentication policy cannot require scopes: " + value.id());
            }
            if (policy.requiredScopes().stream().anyMatch(scope -> scope == null || scope.isBlank())) {
                throw invalid("Authentication policy scopes cannot be blank: " + value.id());
            }
            return new NamedAuthenticationPolicy(value.id(), policy);
        }, "authentication policy");
    }

    private Map<String, NamedTrafficPolicy> trafficPolicies(GatewayProperties properties) {
        return unique(properties.trafficPolicies(), GatewayProperties.Traffic::id, value -> {
            TrafficPolicy policy = new TrafficPolicy(value.requests(), value.webSocket());
            validateBucket(policy.requests(), "request limit", value.id());
            validateBucket(policy.webSocket().establishments(), "WebSocket establishment limit", value.id());
            validateBucket(policy.webSocket().messages(), "WebSocket message limit", value.id());
            if (policy.webSocket().concurrentConnections() < 0) {
                throw invalid("WebSocket connection limit cannot be negative: " + value.id());
            }
            if (policy.webSocket().concurrentConnections() > 0
                    && (policy.webSocket().heartbeatInterval().isZero()
                    || policy.webSocket().heartbeatInterval().isNegative()
                    || policy.webSocket().leaseDuration().compareTo(policy.webSocket().heartbeatInterval()) <= 0)) {
                throw invalid("WebSocket lease must be longer than its heartbeat: " + value.id());
            }
            boolean websocketEnabled = policy.webSocket().concurrentConnections() > 0
                    || policy.webSocket().establishments() != null
                    || policy.webSocket().messages() != null;
            if (policy.requests() == null && !websocketEnabled) {
                throw invalid("Traffic policy must configure at least one limit: " + value.id());
            }
            return new NamedTrafficPolicy(value.id(), policy);
        }, "traffic policy");
    }

    private List<PolicyBinding> bindings(GatewayProperties properties,
                                         Map<String, ServiceDefinition> services,
                                         List<RouteDefinition> routes,
                                         Map<String, NamedAuthenticationPolicy> authentication,
                                         Map<String, NamedTrafficPolicy> traffic) {
        Set<String> routeIds = routes.stream().map(RouteDefinition::id).collect(java.util.stream.Collectors.toSet());
        Map<String, PolicyBinding> bindings = unique(properties.policyBindings(), GatewayProperties.Binding::id,
                value -> new PolicyBinding(value.id(), value.policyType(), value.policyId(), value.scope(),
                        value.resourceId(), value.order(), value.enabled()), "policy binding");
        for (PolicyBinding binding : bindings.values()) {
            if (binding.policyType() == null || binding.scope() == null) {
                throw invalid("Policy binding type and scope are required: " + binding.id());
            }
            if (binding.policyType() == PolicyType.AUTHENTICATION
                    && !authentication.containsKey(binding.policyId())) {
                throw invalid("Unknown authentication policy " + binding.policyId() + " for binding " + binding.id());
            }
            if (binding.policyType() == PolicyType.TRAFFIC && !traffic.containsKey(binding.policyId())) {
                throw invalid("Unknown traffic policy " + binding.policyId() + " for binding " + binding.id());
            }
            boolean knownResource = switch (binding.scope()) {
                case GLOBAL -> binding.resourceId() == null || binding.resourceId().isBlank();
                case SERVICE -> services.containsKey(binding.resourceId());
                case ROUTE -> routeIds.contains(binding.resourceId());
            };
            if (!knownResource) {
                throw invalid("Unknown policy attachment " + binding.scope() + ":" + binding.resourceId());
            }
        }
        return bindings.values().stream().filter(PolicyBinding::enabled)
                .sorted(Comparator.comparingInt(PolicyBinding::order).thenComparing(PolicyBinding::id)).toList();
    }

    private Map<String, EffectivePolicies> compileEffectivePolicies(
            List<RouteDefinition> routes,
            Map<String, NamedAuthenticationPolicy> authentication,
            Map<String, NamedTrafficPolicy> traffic,
            List<PolicyBinding> bindings) {
        Map<String, EffectivePolicies> result = new HashMap<>();
        for (RouteDefinition route : routes) {
            List<PolicyBinding> applicable = bindings.stream().filter(binding -> applies(binding, route)).toList();
            AuthenticationPolicy auth = AuthenticationPolicy.PUBLIC;
            int selectedScope = -1;
            for (PolicyScope scope : PolicyScope.values()) {
                List<PolicyBinding> candidates = applicable.stream()
                        .filter(binding -> binding.policyType() == PolicyType.AUTHENTICATION && binding.scope() == scope)
                        .toList();
                if (candidates.size() > 1) {
                    throw invalid("Conflicting authentication policies for route " + route.id()
                            + " at scope " + scope);
                }
                if (candidates.size() == 1 && scope.ordinal() >= selectedScope) {
                    auth = authentication.get(candidates.getFirst().policyId()).policy();
                    selectedScope = scope.ordinal();
                }
            }
            List<NamedTrafficPolicy> routeTraffic = applicable.stream()
                    .filter(binding -> binding.policyType() == PolicyType.TRAFFIC)
                    .map(binding -> traffic.get(binding.policyId())).distinct().toList();
            result.put(route.id(), new EffectivePolicies(auth, routeTraffic));
        }
        return Map.copyOf(result);
    }

    private boolean applies(PolicyBinding binding, RouteDefinition route) {
        return switch (binding.scope()) {
            case GLOBAL -> true;
            case SERVICE -> binding.resourceId().equals(route.serviceId());
            case ROUTE -> binding.resourceId().equals(route.id());
        };
    }

    private void validateListener(ListenerDefinition listener) {
        requireText(listener.id(), "Listener id");
        if (listener.port() < 0 || listener.port() > 65535) {
            throw invalid("Listener port is invalid: " + listener.id());
        }
        if (listener.protocols().isEmpty()) {
            throw invalid("Listener must declare protocols: " + listener.id());
        }
        if (listener.hostnames().isEmpty()) {
            throw invalid("Listener must declare hostnames: " + listener.id());
        }
        if (listener.tlsMode() != TlsMode.DISABLED) {
            throw invalid("Only DISABLED listener TLS is supported in this phase: " + listener.id());
        }
    }

    private void validateListenerConflicts(List<ListenerDefinition> listeners) {
        for (int left = 0; left < listeners.size(); left++) {
            for (int right = left + 1; right < listeners.size(); right++) {
                ListenerDefinition first = listeners.get(left);
                ListenerDefinition second = listeners.get(right);
                if (first.port() != second.port()
                        || first.protocols().stream().noneMatch(second.protocols()::contains)) {
                    continue;
                }
                boolean overlappingHost = first.hostnames().stream()
                        .anyMatch(one -> second.hostnames().stream().anyMatch(two -> hostPatternsOverlap(one, two)));
                if (overlappingHost) {
                    throw invalid("Ambiguous listeners: " + first.id() + " and " + second.id());
                }
            }
        }
    }

    private boolean hostPatternsOverlap(String first, String second) {
        String left = first.toLowerCase(java.util.Locale.ROOT);
        String right = second.toLowerCase(java.util.Locale.ROOT);
        if ("*".equals(left) || "*".equals(right) || left.equals(right)) {
            return true;
        }
        if (left.startsWith("*.")) {
            return right.endsWith(left.substring(1));
        }
        return right.startsWith("*.") && left.endsWith(right.substring(1));
    }

    private void validateService(ServiceDefinition service, Map<String, UpstreamDefinition> upstreams) {
        requireText(service.id(), "Service id");
        if (!upstreams.containsKey(service.upstreamId())) {
            throw invalid("Unknown upstream " + service.upstreamId() + " for service " + service.id());
        }
        positive(service.connectTimeout(), "connectTimeout", service.id());
        positive(service.responseTimeout(), "responseTimeout", service.id());
        if (service.connectTimeout().toMillis() > Integer.MAX_VALUE) {
            throw invalid("connectTimeout is too large for service " + service.id());
        }
    }

    private void validateUpstream(UpstreamDefinition upstream) {
        requireText(upstream.id(), "Upstream id");
        if (upstream.algorithm() == null) {
            throw invalid("Load-balancing algorithm is required: " + upstream.id());
        }
        if (upstream.algorithm() != LoadBalancingAlgorithm.WEIGHTED_ROUND_ROBIN) {
            throw invalid("Unsupported load-balancing algorithm: " + upstream.algorithm());
        }
    }

    private void validateTarget(TargetDefinition target, Map<String, UpstreamDefinition> upstreams) {
        requireText(target.id(), "Target id");
        if (!upstreams.containsKey(target.upstreamId())) {
            throw invalid("Unknown upstream " + target.upstreamId() + " for target " + target.id());
        }
        URI uri = target.baseUri();
        if (uri == null || !uri.isAbsolute() || uri.getHost() == null) {
            throw invalid("Target must use an absolute URI: " + target.id());
        }
        if (uri.getRawQuery() != null || uri.getRawFragment() != null || uri.getUserInfo() != null) {
            throw invalid("Target URI cannot contain user info, query, or fragment: " + target.id());
        }
        if (target.weight() <= 0) {
            throw invalid("Target weight must be positive: " + target.id());
        }
    }

    private Map<String, List<TargetDefinition>> groupTargets(
            java.util.Collection<TargetDefinition> targets, Map<String, UpstreamDefinition> upstreams) {
        Map<String, List<TargetDefinition>> grouped = new LinkedHashMap<>();
        upstreams.keySet().forEach(id -> grouped.put(id, new ArrayList<>()));
        targets.forEach(target -> grouped.get(target.upstreamId()).add(target));
        grouped.forEach((id, values) -> {
            values.sort(Comparator.comparing(TargetDefinition::id));
            if (values.stream().noneMatch(TargetDefinition::enabled)) {
                throw invalid("Upstream must have at least one enabled target: " + id);
            }
            long totalWeight = values.stream().filter(TargetDefinition::enabled)
                    .mapToLong(TargetDefinition::weight).sum();
            if (totalWeight > Integer.MAX_VALUE) {
                throw invalid("Total target weight is too large for upstream: " + id);
            }
        });
        return grouped;
    }

    private void validateRoutes(List<RouteDefinition> routes,
                                Map<String, ListenerDefinition> listeners,
                                Map<String, ServiceDefinition> services,
                                Map<String, UpstreamDefinition> upstreams,
                                Map<String, List<TargetDefinition>> targets) {
        Set<String> ids = new HashSet<>();
        for (RouteDefinition route : routes) {
            requireText(route.id(), "Route id");
            if (!ids.add(route.id())) {
                throw invalid("Duplicate route id: " + route.id());
            }
            if (route.listenerIds().isEmpty() || !listeners.keySet().containsAll(route.listenerIds())) {
                throw invalid("Unknown or missing listener for route " + route.id());
            }
            if (!services.containsKey(route.serviceId())) {
                throw invalid("Unknown service " + route.serviceId() + " for route " + route.id());
            }
            if (route.protocol() == null || route.listenerIds().stream()
                    .map(listeners::get).noneMatch(listener -> listener.protocols().contains(route.protocol()))) {
                throw invalid("Route protocol is not accepted by its listeners: " + route.id());
            }
            if (route.pathPrefix() == null || !route.pathPrefix().startsWith("/")) {
                throw invalid("Route path must start with /: " + route.id());
            }
            if (route.protocol() == GatewayProtocol.HTTP && route.methods().isEmpty()) {
                throw invalid("HTTP route must declare methods: " + route.id());
            }
            if (route.maxRequestBytes() <= 0) {
                throw invalid("maxRequestBytes must be positive: " + route.id());
            }
            ServiceDefinition service = services.get(route.serviceId());
            for (TargetDefinition target : targets.get(service.upstreamId())) {
                validateScheme(route, target.baseUri());
            }
        }
        rejectOverlappingRoutes(routes);
    }

    private void rejectOverlappingRoutes(List<RouteDefinition> routes) {
        for (int left = 0; left < routes.size(); left++) {
            for (int right = left + 1; right < routes.size(); right++) {
                RouteDefinition first = routes.get(left);
                RouteDefinition second = routes.get(right);
                if (first.protocol() != second.protocol() || first.priority() != second.priority()
                        || !first.pathPrefix().equals(second.pathPrefix())
                        || first.listenerIds().stream().noneMatch(second.listenerIds()::contains)) {
                    continue;
                }
                boolean overlap = first.protocol() == GatewayProtocol.WEBSOCKET
                        || first.methods().stream().anyMatch(second.methods()::contains);
                if (overlap) {
                    throw invalid("Ambiguous routes: " + first.id() + " and " + second.id());
                }
            }
        }
    }

    private void validateScheme(RouteDefinition route, URI uri) {
        Set<String> allowed = route.protocol() == GatewayProtocol.HTTP
                ? Set.of("http", "https") : Set.of("ws", "wss");
        if (!allowed.contains(uri.getScheme().toLowerCase())) {
            throw invalid("Target scheme does not match route protocol: " + route.id());
        }
    }

    private void validateBucket(TokenBucketPolicy policy, String label, String id) {
        if (policy != null && !policy.enabled()) {
            throw invalid(label + " must use positive capacity, refill and period: " + id);
        }
    }

    private static <S, T> Map<String, T> unique(List<S> values, Function<S, String> id,
                                                Function<S, T> mapper, String label) {
        Map<String, T> result = new LinkedHashMap<>();
        for (S value : values) {
            String key = id.apply(value);
            requireText(key, capitalize(label) + " id");
            if (result.putIfAbsent(key, mapper.apply(value)) != null) {
                throw invalid("Duplicate " + label + " id: " + key);
            }
        }
        return Map.copyOf(result);
    }

    private static void requireNonEmpty(List<?> values, String label) {
        if (values.isEmpty()) {
            throw invalid("At least one " + label + " must be configured");
        }
    }

    private static void positive(Duration duration, String name, String id) {
        if (duration == null || duration.isZero() || duration.isNegative()) {
            throw invalid(name + " must be positive for service " + id);
        }
    }

    private static void requireText(String value, String label) {
        if (value == null || value.isBlank()) {
            throw invalid(label + " is required");
        }
    }

    private static String defaultText(String value, String fallback) {
        return value == null || value.isBlank() ? fallback : value;
    }

    private static String capitalize(String value) {
        return Character.toUpperCase(value.charAt(0)) + value.substring(1);
    }

    private static IllegalStateException invalid(String message) {
        return new IllegalStateException(message);
    }
}
