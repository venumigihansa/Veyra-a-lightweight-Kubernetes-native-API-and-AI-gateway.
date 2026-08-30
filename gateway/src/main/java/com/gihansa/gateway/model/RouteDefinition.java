package com.gihansa.gateway.model;

import java.util.List;
import java.util.Set;

import org.springframework.http.HttpMethod;

public record RouteDefinition(
        String id,
        GatewayProtocol protocol,
        String pathPrefix,
        Set<HttpMethod> methods,
        String backendId,
        boolean stripPrefix,
        int priority,
        long maxRequestBytes,
        Set<String> requestHeaders,
        Set<String> responseHeaders,
        List<String> subprotocols) {

    public RouteDefinition {
        methods = methods == null ? Set.of() : Set.copyOf(methods);
        requestHeaders = requestHeaders == null ? Set.of() : normalize(requestHeaders);
        responseHeaders = responseHeaders == null ? Set.of() : normalize(responseHeaders);
        subprotocols = subprotocols == null ? List.of() : List.copyOf(subprotocols);
    }

    private static Set<String> normalize(Set<String> names) {
        return names.stream().map(String::toLowerCase).collect(java.util.stream.Collectors.toUnmodifiableSet());
    }
}
