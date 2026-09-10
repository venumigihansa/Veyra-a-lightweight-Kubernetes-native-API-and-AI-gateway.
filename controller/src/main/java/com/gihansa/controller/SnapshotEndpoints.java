package com.gihansa.controller;

import com.gihansa.gateway.kubernetes.*;
import com.gihansa.kubernetes.Resources;
import io.fabric8.kubernetes.api.model.authentication.TokenReviewBuilder;
import io.fabric8.kubernetes.client.KubernetesClient;
import org.springframework.http.*;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;
import reactor.core.publisher.Mono;
import reactor.core.scheduler.Schedulers;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import java.time.Instant;
import java.util.*;

@RestController
@RequestMapping("/internal/v1/gateways/{uid}")
public final class SnapshotEndpoints {
    public record Acknowledgement(String podUid, long revision, boolean installed) {}
    private final ResourceCache cache;
    private final Resources resources;
    private final KubernetesClient client;
    private final ControllerProperties properties;
    private final SnapshotRepository repository;
    private final ObjectMapper json;
    public SnapshotEndpoints(ResourceCache cache, Resources resources, KubernetesClient client, ControllerProperties properties, SnapshotRepository repository, ObjectMapper json) {
        this.cache = cache; this.resources = resources; this.client = client; this.properties = properties; this.repository = repository; this.json = json;
    }
    @GetMapping("/snapshot")
    public Mono<ResponseEntity<SnapshotEnvelope>> latest(@PathVariable String uid, @RequestHeader(HttpHeaders.AUTHORIZATION) String authorization,
                                                          @RequestHeader(value=HttpHeaders.IF_NONE_MATCH, required=false) String etag) {
        return Mono.fromCallable(() -> {
            JsonNode gateway = authenticate(uid, authorization).gateway();
            var state = cache.snapshot();
            var configMap = GatewayTranslator.find(state, "ConfigMap", Resources.namespace(gateway), SnapshotRepository.name(uid));
            if (configMap == null) throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "Snapshot not published");
            var envelope = repository.decode(configMap);
            String current = "\"" + envelope.checksum() + "\"";
            if (current.equals(etag)) return ResponseEntity.status(304).eTag(current).<SnapshotEnvelope>build();
            return ResponseEntity.ok().eTag(current).header("X-Snapshot-Signature", SnapshotIntegrity.signature(properties.snapshotSecret(), uid, envelope.revision(), envelope.checksum())).body(envelope);
        }).subscribeOn(Schedulers.boundedElastic());
    }
    @PostMapping("/acknowledgements")
    public Mono<ResponseEntity<Void>> acknowledge(@PathVariable String uid, @RequestHeader(HttpHeaders.AUTHORIZATION) String authorization,
                                                  @RequestBody Acknowledgement ack) {
        return Mono.fromCallable(() -> {
            var identity = authenticate(uid, authorization);
            if (!ack.podUid().equals(Resources.uid(identity.pod()))) throw new ResponseStatusException(HttpStatus.FORBIDDEN);
            var configMap = resources.get("ConfigMap", Resources.namespace(identity.gateway()), SnapshotRepository.name(uid));
            if (configMap == null || repository.decode(configMap).revision() != ack.revision())
                throw new ResponseStatusException(HttpStatus.CONFLICT, "Revision is not current");
            // Pod annotations are persisted, so another controller replica can evaluate rollout status.
            var pod = resources.get("Pod", Resources.namespace(identity.gateway()), Resources.name(identity.pod()));
            if (pod == null || !ack.podUid().equals(Resources.uid(pod))) throw new ResponseStatusException(HttpStatus.FORBIDDEN);
            var copy = (tools.jackson.databind.node.ObjectNode) pod.deepCopy();
            var meta = (tools.jackson.databind.node.ObjectNode) copy.path("metadata");
            var annotations = meta.has("annotations") ? (tools.jackson.databind.node.ObjectNode) meta.path("annotations") : meta.putObject("annotations");
            annotations.put("minigateway.io/snapshot-revision", Long.toString(ack.revision()));
            annotations.put("minigateway.io/snapshot-installed", Boolean.toString(ack.installed()));
            resources.replace(copy);
            cache.retry();
            return ResponseEntity.noContent().<Void>build();
        }).subscribeOn(Schedulers.boundedElastic());
    }
    private record Identity(JsonNode gateway, JsonNode pod) {}
    private Identity authenticate(String uid, String authorization) {
        if (!cache.synced()) throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "Caches not synchronized");
        if (!authorization.startsWith("Bearer ")) throw new ResponseStatusException(HttpStatus.UNAUTHORIZED);
        var review = client.authentication().v1().tokenReviews().create(new TokenReviewBuilder().withNewSpec()
                .withToken(authorization.substring(7)).withAudiences("minigateway-controller").endSpec().build());
        var status = review.getStatus();
        if (status == null || !Boolean.TRUE.equals(status.getAuthenticated()) || status.getUser() == null
                || status.getAudiences() == null || !status.getAudiences().contains("minigateway-controller"))
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED);
        var state = cache.snapshot();
        var gateway = state.getOrDefault("Gateway", List.of()).stream().filter(g -> uid.equals(Resources.uid(g))).findFirst()
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));
        String expected = "system:serviceaccount:" + Resources.namespace(gateway) + ":" + GatewayProvisioner.name(gateway);
        if (!expected.equals(status.getUser().getUsername())) throw new ResponseStatusException(HttpStatus.FORBIDDEN);
        var extra = status.getUser().getExtra();
        var podUids = extra == null ? null : extra.get("authentication.kubernetes.io/pod-uid");
        if (podUids == null || podUids.size() != 1) throw new ResponseStatusException(HttpStatus.FORBIDDEN, "A pod-bound identity is required");
        var pod = state.getOrDefault("Pod", List.of()).stream().filter(p -> Resources.uid(p).equals(podUids.getFirst())
                && Resources.namespace(gateway).equals(Resources.namespace(p)) && uid.equals(p.at("/metadata/labels/minigateway.io~1gateway-uid").asText())
                && !p.path("metadata").has("deletionTimestamp")).findFirst().orElseThrow(() -> new ResponseStatusException(HttpStatus.FORBIDDEN));
        return new Identity(gateway, pod);
    }
}
