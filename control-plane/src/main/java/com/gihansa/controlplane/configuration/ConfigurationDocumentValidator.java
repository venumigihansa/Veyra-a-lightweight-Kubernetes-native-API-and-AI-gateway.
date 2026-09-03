package com.gihansa.controlplane.configuration;

import java.net.URI;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import tools.jackson.databind.JsonNode;
import org.springframework.stereotype.Component;

@Component
public final class ConfigurationDocumentValidator {
    private static final List<String> REQUIRED_ARRAYS = List.of(
            "listeners", "services", "upstreams", "targets", "routes",
            "authenticationPolicies", "trafficPolicies", "policyBindings");

    public List<String> validate(JsonNode document) {
        List<String> errors = new ArrayList<>();
        if (document == null || !document.isObject()) return List.of("Configuration must be a JSON object");
        REQUIRED_ARRAYS.forEach(name -> {
            if (!document.path(name).isArray()) errors.add(name + " must be an array");
        });
        if (!errors.isEmpty()) return List.copyOf(errors);

        Set<String> listenerIds = ids(document, "listeners", errors);
        Set<String> serviceIds = ids(document, "services", errors);
        Set<String> upstreamIds = ids(document, "upstreams", errors);
        ids(document, "targets", errors);
        Set<String> routeIds = ids(document, "routes", errors);
        Set<String> authIds = ids(document, "authenticationPolicies", errors);
        Set<String> trafficIds = ids(document, "trafficPolicies", errors);
        ids(document, "policyBindings", errors);

        document.path("services").forEach(service -> reference(errors, "service " + text(service, "id"),
                text(service, "upstreamId"), upstreamIds, "upstream"));
        document.path("targets").forEach(target -> {
            reference(errors, "target " + text(target, "id"), text(target, "upstreamId"), upstreamIds, "upstream");
            try {
                URI uri = URI.create(text(target, "baseUri"));
                if (uri.getHost() == null || !Set.of("http", "https", "ws", "wss").contains(uri.getScheme()))
                    errors.add("target " + text(target, "id") + " has an invalid baseUri");
            } catch (RuntimeException failure) {
                errors.add("target " + text(target, "id") + " has an invalid baseUri");
            }
        });
        document.path("routes").forEach(route -> {
            reference(errors, "route " + text(route, "id"), text(route, "serviceId"), serviceIds, "service");
            route.path("listenerIds").forEach(listener -> reference(errors, "route " + text(route, "id"),
                    listener.asText(), listenerIds, "listener"));
        });
        document.path("policyBindings").forEach(binding -> {
            Set<String> policies = "AUTHENTICATION".equals(text(binding, "policyType")) ? authIds : trafficIds;
            reference(errors, "binding " + text(binding, "id"), text(binding, "policyId"), policies, "policy");
            if ("ROUTE".equals(text(binding, "scope"))) reference(errors, "binding " + text(binding, "id"),
                    text(binding, "resourceId"), routeIds, "route");
            if ("SERVICE".equals(text(binding, "scope"))) reference(errors, "binding " + text(binding, "id"),
                    text(binding, "resourceId"), serviceIds, "service");
        });
        upstreamIds.forEach(upstream -> {
            boolean enabled = document.path("targets").valueStream().anyMatch(target ->
                    upstream.equals(text(target, "upstreamId")) && target.path("enabled").asBoolean());
            if (!enabled) errors.add("upstream " + upstream + " has no enabled target");
        });
        return List.copyOf(errors);
    }

    private Set<String> ids(JsonNode document, String field, List<String> errors) {
        Set<String> values = new HashSet<>();
        document.path(field).forEach(item -> {
            String id = text(item, "id");
            if (id.isBlank()) errors.add(field + " contains an item without an id");
            else if (!values.add(id)) errors.add(field + " contains duplicate id " + id);
        });
        return values;
    }

    private void reference(List<String> errors, String owner, String id, Set<String> values, String kind) {
        if (id.isBlank() || !values.contains(id)) errors.add(owner + " references missing " + kind + " " + id);
    }

    private String text(JsonNode node, String field) { return node.path(field).asText(""); }
}
