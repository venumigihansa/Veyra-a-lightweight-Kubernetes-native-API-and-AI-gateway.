package com.gihansa.gateway.kubernetes;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import com.gihansa.gateway.model.AuthenticationPolicy;
import com.gihansa.gateway.model.NamedTrafficPolicy;
import tools.jackson.databind.JsonNode;

/** Wire contract for compiled Kubernetes resources; never contains credential or private-key bytes. */
public record GatewayApiConfiguration(String gatewayUid, List<Listener> listeners, List<Rule> rules) {
    public GatewayApiConfiguration {
        listeners = List.copyOf(listeners);
        rules = List.copyOf(rules);
    }
    public record Listener(String name, int port, int containerPort, String hostname,
                           String protocol, String certificateDirectory) {}
    public record Backend(String id, String uri, int weight, int errorStatus) {}
    public record Rule(String id, String listener, List<String> hostnames, String pathType,
                       String path, String method, Map<String, String> headers,
                       Map<String, String> queryParams, Instant createdAt, String resourceName,
                       int ruleIndex, List<Backend> backends, List<JsonNode> filters,
                       AuthenticationPolicy authentication, List<NamedTrafficPolicy> traffic,
                       boolean blocked) {
        public Rule {
            hostnames = List.copyOf(hostnames); headers = Map.copyOf(headers);
            queryParams = Map.copyOf(queryParams); backends = List.copyOf(backends);
            filters = filters.stream().map(filter -> (JsonNode) filter.deepCopy()).toList(); traffic = List.copyOf(traffic);
        }
        @Override public List<JsonNode> filters() { return filters.stream().map(filter -> (JsonNode) filter.deepCopy()).toList(); }
    }
}
