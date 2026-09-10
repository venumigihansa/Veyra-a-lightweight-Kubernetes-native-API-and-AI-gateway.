package com.gihansa.controlplane.kubernetes;

import com.gihansa.kubernetes.Resources;
import com.gihansa.controlplane.admin.AdminClientRepository;
import io.fabric8.kubernetes.client.KubernetesClient;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.*;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;
import reactor.core.publisher.Mono;
import reactor.core.scheduler.Schedulers;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.node.ObjectNode;
import java.security.Principal;
import java.util.*;
import java.util.concurrent.Callable;

@RestController
@RequestMapping("/api/v1/kubernetes")
@ConditionalOnProperty(name="minigateway.kubernetes.enabled", havingValue="true")
public final class KubernetesAdminController {
    private static final Map<String,String> KINDS = Map.of("gateways", "Gateway", "httproutes", "HTTPRoute", "policies", "MiniGatewayPolicy", "services", "Service");
    private final Set<String> namespaces;
    private final Resources resources;
    private final KubernetesClient client;
    private final AdminClientRepository audit;
    private final ObjectMapper json;
    public KubernetesAdminController(@Value("${minigateway.kubernetes.admin-namespaces}") List<String> namespaces,
                                      Resources resources, KubernetesClient client, AdminClientRepository audit, ObjectMapper json) {
        this.namespaces = Set.copyOf(namespaces); this.resources = resources; this.client = client; this.audit = audit; this.json = json;
        if (this.namespaces.isEmpty() || this.namespaces.contains("*")) throw new IllegalArgumentException("Explicit admin namespaces required");
    }
    @GetMapping("/namespaces") public Set<String> namespaces() { return namespaces; }
    @GetMapping("/namespaces/{namespace}/{plural}")
    public Mono<List<JsonNode>> list(@PathVariable String namespace, @PathVariable String plural) {
        String kind = authorize(namespace, plural, false);
        return io(() -> client.genericKubernetesResources(Resources.api(kind), kind).inNamespace(namespace).list().getItems().stream().map(resources::json).map(this::decorate).toList());
    }
    @GetMapping("/namespaces/{namespace}/{plural}/{name}")
    public Mono<JsonNode> get(@PathVariable String namespace, @PathVariable String plural, @PathVariable String name) {
        String kind = authorize(namespace, plural, false);
        return io(() -> { JsonNode value = resources.get(kind, namespace, name); if (value == null) throw new ResponseStatusException(HttpStatus.NOT_FOUND); return decorate(value); });
    }
    @PostMapping("/namespaces/{namespace}/{plural}")
    public Mono<JsonNode> create(@PathVariable String namespace, @PathVariable String plural, @RequestBody JsonNode body, Principal actor) {
        String kind = authorize(namespace, plural, true);
        ObjectNode value = sanitize(body, namespace, kind, null);
        return audit.audit(actor.getName(), "kubernetes.create.requested", kind, namespace + "/" + Resources.name(value), UUID.randomUUID().toString())
                .then(io(() -> {
                    client.resource(resources.resource(value)).dryRun().create();
                    return decorate(resources.create(value));
                }));
    }
    @PutMapping("/namespaces/{namespace}/{plural}/{name}")
    public Mono<JsonNode> update(@PathVariable String namespace, @PathVariable String plural, @PathVariable String name, @RequestBody JsonNode body, Principal actor) {
        String kind = authorize(namespace, plural, true);
        ObjectNode value = sanitize(body, namespace, kind, name);
        String version = body.at("/metadata/resourceVersion").asText();
        if (version.isBlank()) throw new ResponseStatusException(HttpStatus.CONFLICT, "resourceVersion required; reload before editing");
        return audit.audit(actor.getName(), "kubernetes.update.requested", kind, namespace + "/" + name, UUID.randomUUID().toString())
                .then(io(() -> {
                    JsonNode old = editable(kind, namespace, name);
                    if (!version.equals(old.at("/metadata/resourceVersion").asText())) throw new ResponseStatusException(HttpStatus.CONFLICT, "Resource changed; reload before editing");
                    var copy = (ObjectNode) old.deepCopy(); copy.set("spec", value.path("spec"));
                    client.resource(resources.resource(copy)).dryRun().update();
                    return decorate(resources.replace(copy));
                }));
    }
    @DeleteMapping("/namespaces/{namespace}/{plural}/{name}")
    public Mono<ResponseEntity<Void>> delete(@PathVariable String namespace, @PathVariable String plural, @PathVariable String name,
            @RequestHeader(HttpHeaders.IF_MATCH) String version, Principal actor) {
        String kind = authorize(namespace, plural, true);
        return audit.audit(actor.getName(), "kubernetes.delete.requested", kind, namespace + "/" + name, UUID.randomUUID().toString()).then(io(() -> {
            JsonNode old = editable(kind, namespace, name);
            if (!version.replace("\"", "").equals(old.at("/metadata/resourceVersion").asText())) throw new ResponseStatusException(HttpStatus.CONFLICT);
            client.resource(resources.resource(old)).lockResourceVersion(old.at("/metadata/resourceVersion").asText()).delete();
            return ResponseEntity.noContent().<Void>build();
        }));
    }
    private String authorize(String namespace, String plural, boolean write) {
        if (!namespaces.contains(namespace)) throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Namespace not permitted");
        String kind = KINDS.get(plural);
        if (kind == null || write && "Service".equals(kind)) throw new ResponseStatusException(HttpStatus.METHOD_NOT_ALLOWED);
        return kind;
    }
    static boolean externallyManaged(JsonNode value) {
        if (!"admin-ui".equals(value.at("/metadata/labels/minigateway.io~1managed-by").asText())) return true;
        String labels = value.at("/metadata/labels").toString(), annotations = value.at("/metadata/annotations").toString();
        if (labels.contains("argocd.argoproj.io") || labels.contains("toolkit.fluxcd.io") || annotations.contains("meta.helm.sh")) return true;
        for (JsonNode field : value.at("/metadata/managedFields")) {
            String manager = field.path("manager").asText();
            if (manager.contains("argocd") || manager.contains("kustomize-controller") || manager.contains("helm")) return true;
        }
        return false;
    }
    private JsonNode editable(String kind, String namespace, String name) {
        JsonNode old = resources.get(kind, namespace, name);
        if (old == null) throw new ResponseStatusException(HttpStatus.NOT_FOUND);
        if (externallyManaged(old)) throw new ResponseStatusException(HttpStatus.CONFLICT, "Externally managed resource is read-only");
        return old;
    }
    private JsonNode decorate(JsonNode value) { var copy = (ObjectNode) value.deepCopy(); copy.put("readOnly", externallyManaged(value)); return copy; }
    private ObjectNode sanitize(JsonNode body, String namespace, String kind, String name) {
        String actualName = Resources.name(body);
        if (!actualName.matches("[a-z0-9]([-a-z0-9.]*[a-z0-9])?") || actualName.length() > 253 || name != null && !name.equals(actualName))
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Invalid resource name");
        if (!body.path("spec").isObject()) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "spec required");
        var value = json.createObjectNode().put("apiVersion", Resources.api(kind)).put("kind", kind);
        value.putObject("metadata").put("name", actualName).put("namespace", namespace).putObject("labels").put("minigateway.io/managed-by", "admin-ui");
        value.set("spec", body.path("spec")); return value;
    }
    private <T> Mono<T> io(Callable<T> operation) {
        return Mono.fromCallable(operation).subscribeOn(Schedulers.boundedElastic()).onErrorMap(io.fabric8.kubernetes.client.KubernetesClientException.class,
                e -> new ResponseStatusException(HttpStatusCode.valueOf(e.getCode() >= 400 && e.getCode() < 600 ? e.getCode() : 503), "Kubernetes operation rejected"));
    }
}
