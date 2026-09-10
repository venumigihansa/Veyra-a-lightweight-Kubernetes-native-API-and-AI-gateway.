package com.gihansa.controller;

import com.gihansa.kubernetes.Resources;
import jakarta.annotation.PostConstruct;
import jakarta.annotation.PreDestroy;
import org.springframework.stereotype.Component;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.node.ObjectNode;
import tools.jackson.databind.node.ArrayNode;
import java.time.Instant;
import java.util.*;
import java.util.concurrent.*;

@Component
public final class GatewayReconciler {
    private static final org.slf4j.Logger log = org.slf4j.LoggerFactory.getLogger(GatewayReconciler.class);
    private final ResourceCache cache;
    private final ControllerLeadership leadership;
    private final Resources resources;
    private final GatewayTranslator translator;
    private final GatewayProvisioner provisioner;
    private final SnapshotRepository snapshots;
    private final ObjectMapper json;
    private final ControllerProperties properties;
    private final ScheduledExecutorService worker = Executors.newSingleThreadScheduledExecutor(Thread.ofPlatform().name("gateway-reconcile").factory());
    private int failures;
    private long retryAt;
    public GatewayReconciler(ResourceCache cache, ControllerLeadership leadership, Resources resources, GatewayTranslator translator,
                             GatewayProvisioner provisioner, SnapshotRepository snapshots, ObjectMapper json, ControllerProperties properties) {
        this.cache = cache; this.leadership = leadership; this.resources = resources; this.translator = translator;
        this.provisioner = provisioner; this.snapshots = snapshots; this.json = json; this.properties = properties;
    }
    @PostConstruct void start() { worker.scheduleWithFixedDelay(this::tick, 0, 1, TimeUnit.SECONDS); }
    void tick() {
        if (!cache.synced() || !leadership.renew() || System.nanoTime() < retryAt) return;
        if (!cache.takeDirty()) return;
        try {
            var state = cache.snapshot();
            boolean hadFailure = false;
            for (var policy : state.getOrDefault("MiniGatewayPolicy",List.of())) {
                var status = json.createObjectNode();
                status.set("conditions",conditions(policy,translator.policyConditions(policy,state),policy.at("/status/conditions")));
                updateStatus(policy,status);
            }
            var classes = state.getOrDefault("GatewayClass", List.of()).stream()
                    .filter(c -> Resources.CONTROLLER.equals(c.at("/spec/controllerName").asText())).toList();
            for (var clazz : classes) {
                var status = json.createObjectNode(); status.set("conditions", conditions(clazz,
                        List.of(new GatewayTranslator.Condition("Accepted", true, "Accepted", "GatewayClass supported")), clazz.path("status").path("conditions")));
                updateStatus(clazz, status);
            }
            for (var gateway : state.getOrDefault("Gateway", List.of())) {
                if (classes.stream().noneMatch(c -> Resources.name(c).equals(gateway.at("/spec/gatewayClassName").asText()))) continue;
                if (gateway.path("metadata").has("deletionTimestamp")) continue;
                try { reconcile(gateway, state); }
                catch (RuntimeException error) {
                    log.warn("Gateway {}/{} reconciliation failed: {}", Resources.namespace(gateway), Resources.name(gateway), error.getClass().getSimpleName());
                    var status = gateway.path("status").isObject() ? (ObjectNode) gateway.path("status").deepCopy() : json.createObjectNode();
                    String message = "Snapshot exceeds 512 KiB".equals(error.getMessage())
                            ? "Compiled snapshot exceeds the 512 KiB limit; reduce this Gateway configuration"
                            : "Configuration or provisioning failed; inspect controller logs";
                    status.set("conditions", conditions(gateway, List.of(new GatewayTranslator.Condition("Programmed", false, "Invalid", message)), gateway.at("/status/conditions")));
                    try { updateStatus(gateway, status); } catch (RuntimeException ignored) { /* retry below */ }
                    hadFailure = true;
                }
            }
            if (hadFailure) { failures = Math.min(failures + 1,2); retryAt = System.nanoTime() + TimeUnit.SECONDS.toNanos(1L << failures); cache.retry(); }
            else failures = 0;
        } catch (RuntimeException error) {
            failures = Math.min(failures + 1, 5); retryAt = System.nanoTime() + TimeUnit.SECONDS.toNanos(1L << failures); cache.retry();
            log.warn("Reconciliation will retry after a failed cluster operation ({})", error.getClass().getSimpleName());
        }
    }
    private void reconcile(JsonNode gateway, Map<String,List<JsonNode>> state) {
        var translated = translator.translate(gateway, state);
        // Compile before publishing; an observed deletion legitimately compiles an empty configuration.
        new com.gihansa.gateway.kubernetes.GatewayApiCompiler().compile(translated.configuration());
        provisioner.reconcile(gateway, translated);
        if (!leadership.renew()) throw new IllegalStateException("Leadership lost");
        var envelope = snapshots.publish(gateway, translated.configuration());
        String uid = Resources.uid(gateway);
        var pods = state.getOrDefault("Pod", List.of()).stream().filter(p -> uid.equals(p.at("/metadata/labels/minigateway.io~1gateway-uid").asText())
                && !p.path("metadata").has("deletionTimestamp") && GatewayTranslator.list(p.at("/status/conditions")).stream()
                .anyMatch(c -> "Ready".equals(c.path("type").asText()) && "True".equals(c.path("status").asText()))).toList();
        boolean programmed = pods.size() >= properties.replicas() && pods.stream().allMatch(p ->
                Long.toString(envelope.revision()).equals(p.at("/metadata/annotations/minigateway.io~1snapshot-revision").asText())
                        && "true".equals(p.at("/metadata/annotations/minigateway.io~1snapshot-installed").asText()));
        var status = json.createObjectNode();
        var service = GatewayTranslator.find(state, "Service", Resources.namespace(gateway), GatewayProvisioner.name(gateway));
        if (service != null && service.at("/spec/clusterIP").asText().matches("[0-9a-fA-F:.]+"))
            status.putArray("addresses").addObject().put("type", "IPAddress").put("value", service.at("/spec/clusterIP").asText());
        boolean accepted = !translated.configuration().listeners().isEmpty();
        status.set("conditions", conditions(gateway, List.of(new GatewayTranslator.Condition("Accepted", accepted, accepted ? "Accepted" : "ListenersNotValid", "Listener validation completed"),
                new GatewayTranslator.Condition("Programmed", programmed && accepted, programmed && accepted ? "Programmed" : "Pending", "Waiting for ready replicas to acknowledge configuration")), gateway.at("/status/conditions")));
        var listeners = status.putArray("listeners");
        translated.listeners().forEach((name, values) -> {
            var listener = listeners.addObject().put("name", name);
            var kinds = listener.putArray("supportedKinds");
            var definition = GatewayTranslator.list(gateway.at("/spec/listeners")).stream().filter(l -> name.equals(l.path("name").asText())).findFirst().orElseThrow();
            if (!definition.at("/allowedRoutes/kinds").isArray() || GatewayTranslator.list(definition.at("/allowedRoutes/kinds")).stream()
                    .anyMatch(k -> "HTTPRoute".equals(k.path("kind").asText()) && "gateway.networking.k8s.io".equals(k.path("group").asText("gateway.networking.k8s.io"))))
                kinds.addObject().put("group", "gateway.networking.k8s.io").put("kind", "HTTPRoute");
            listener.put("attachedRoutes", translator.attachedRouteCount(gateway, definition, state));
            var old = GatewayTranslator.list(gateway.at("/status/listeners")).stream().filter(l -> name.equals(l.path("name").asText())).findFirst().orElse(json.createObjectNode());
            var all = new ArrayList<>(values); all.add(new GatewayTranslator.Condition("Programmed", programmed && values.stream().allMatch(GatewayTranslator.Condition::value), programmed ? "Programmed" : "Pending", "Replica installation status"));
            listener.set("conditions", conditions(gateway, all, old.path("conditions")));
        });
        updateStatus(gateway, status);
        // Aggregate all parents before a single write, retaining statuses written by other controllers.
        var byRoute = translated.routes().stream().collect(java.util.stream.Collectors.groupingBy(r -> Resources.uid(r.route())));
        byRoute.values().forEach(entries -> {
            JsonNode route = entries.getFirst().route();
            ObjectNode routeStatus = json.createObjectNode(); var parents = routeStatus.putArray("parents");
            for (JsonNode previous : route.at("/status/parents")) {
                boolean ours = Resources.CONTROLLER.equals(previous.path("controllerName").asText()) && entries.stream().anyMatch(e -> e.parent().equals(previous.path("parentRef")));
                if (!ours) parents.add(previous);
            }
            for (var entry : entries) {
                var parent = parents.addObject().put("controllerName", Resources.CONTROLLER); parent.set("parentRef", entry.parent());
                var old = GatewayTranslator.list(route.at("/status/parents")).stream().filter(p -> p.path("parentRef").equals(entry.parent()) && Resources.CONTROLLER.equals(p.path("controllerName").asText())).findFirst().orElse(json.createObjectNode());
                parent.set("conditions", conditions(route, entry.conditions(), old.path("conditions")));
            }
            updateStatus(route, routeStatus);
        });
    }
    private ArrayNode conditions(JsonNode resource, List<GatewayTranslator.Condition> values, JsonNode previous) {
        ArrayNode result = json.createArrayNode();
        for (var c : values) {
            String value = c.value() ? "True" : "False";
            String time = GatewayTranslator.list(previous).stream().filter(p -> c.type().equals(p.path("type").asText()) && value.equals(p.path("status").asText()))
                    .map(p -> p.path("lastTransitionTime").asText()).findFirst().orElse(Instant.now().toString());
            result.addObject().put("type", c.type()).put("status", value).put("reason", c.reason()).put("message", c.message())
                    .put("observedGeneration", resource.at("/metadata/generation").asLong()).put("lastTransitionTime", time);
        }
        return result;
    }
    private void updateStatus(JsonNode resource, JsonNode status) {
        if (!status.equals(resource.path("status"))) { if (!leadership.renew()) throw new IllegalStateException("Leadership lost"); resources.status(resource, status); }
    }
    @PreDestroy void stop() { worker.shutdownNow(); }
}
