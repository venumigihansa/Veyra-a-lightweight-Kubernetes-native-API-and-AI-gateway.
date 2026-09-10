package com.gihansa.kubernetes;

import java.util.List;
import io.fabric8.kubernetes.api.model.GenericKubernetesResource;
import io.fabric8.kubernetes.client.KubernetesClient;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.node.ObjectNode;

/** Version-pinned resource definitions. No executable application dependency. */
public final class Resources {
    public static final String API = "gateway.networking.k8s.io/v1";
    public static final String POLICY_API = "configuration.minigateway.io/v1alpha1";
    public static final String OWNER = "minigateway.io/gateway-uid";
    public static final String CONTROLLER = "minigateway.io/gateway-controller";
    public static final List<String> KINDS = List.of("GatewayClass", "Gateway", "HTTPRoute", "ReferenceGrant",
            "Service", "Namespace", "Secret", "EndpointSlice", "MiniGatewayPolicy", "ConfigMap", "Pod");
    private final KubernetesClient client;
    private final ObjectMapper json;
    public Resources(KubernetesClient client, ObjectMapper json) { this.client = client; this.json = json; }
    public static String api(String kind) {
        return switch (kind) {
            case "GatewayClass", "Gateway", "HTTPRoute", "ReferenceGrant" -> API;
            case "MiniGatewayPolicy" -> POLICY_API;
            case "EndpointSlice" -> "discovery.k8s.io/v1";
            case "Deployment" -> "apps/v1";
            case "PodDisruptionBudget" -> "policy/v1";
            case "Lease" -> "coordination.k8s.io/v1";
            case "NetworkPolicy" -> "networking.k8s.io/v1";
            default -> "v1";
        };
    }
    public JsonNode json(GenericKubernetesResource value) {
        return json.readTree(client.getKubernetesSerialization().asJson(value));
    }
    public List<JsonNode> list(String kind) {
        return client.genericKubernetesResources(api(kind), kind).inAnyNamespace().list().getItems().stream()
                .map(this::json).toList();
    }
    public JsonNode get(String kind, String ns, String name) {
        var value = client.genericKubernetesResources(api(kind), kind).inNamespace(ns).withName(name).get();
        return value == null ? null : json(value);
    }
    public GenericKubernetesResource resource(JsonNode value) {
        return client.getKubernetesSerialization().unmarshal(value.toString(), GenericKubernetesResource.class);
    }
    public JsonNode apply(JsonNode value) {
        return json(client.resource(resource(value)).fieldManager("minigateway-controller").serverSideApply());
    }
    public JsonNode replace(JsonNode value) { return json(client.resource(resource(value)).update()); }
    public JsonNode create(JsonNode value) { return json(client.resource(resource(value)).create()); }
    public void status(JsonNode value, JsonNode status) {
        ObjectNode copy = (ObjectNode) value.deepCopy(); copy.set("status", status);
        client.resource(resource(copy)).updateStatus();
    }
    public static String name(JsonNode value) { return value.at("/metadata/name").asText(); }
    public static String namespace(JsonNode value) { return value.at("/metadata/namespace").asText("default"); }
    public static String uid(JsonNode value) { return value.at("/metadata/uid").asText(); }
}
