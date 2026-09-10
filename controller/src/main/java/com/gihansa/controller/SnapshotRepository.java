package com.gihansa.controller;

import com.gihansa.gateway.kubernetes.*;
import com.gihansa.kubernetes.Resources;
import org.springframework.stereotype.Component;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.node.ObjectNode;
import java.nio.charset.StandardCharsets;
import java.time.Instant;

/** Durable per-Gateway revisions; no signing key or certificate private key enters the document. */
@Component
public final class SnapshotRepository {
    private final Resources resources;
    private final ObjectMapper json;
    public SnapshotRepository(Resources resources, ObjectMapper json) { this.resources = resources; this.json = json; }
    public static String name(String uid) { return "mg-" + uid + "-snapshot"; }
    public SnapshotEnvelope publish(JsonNode gateway, GatewayApiConfiguration configuration) {
        String checksum = SnapshotIntegrity.configurationChecksum(json, configuration);
        String ns = Resources.namespace(gateway), uid = Resources.uid(gateway);
        for (int attempt = 0; attempt < 5; attempt++) {
            JsonNode current = resources.get("ConfigMap", ns, name(uid));
            if (current != null && (!uid.equals(current.at("/metadata/labels/minigateway.io~1gateway-uid").asText())
                    || GatewayTranslator.list(current.at("/metadata/ownerReferences")).stream().noneMatch(owner ->
                    uid.equals(owner.path("uid").asText()) && "Gateway".equals(owner.path("kind").asText())
                            && Resources.API.equals(owner.path("apiVersion").asText()) && owner.path("controller").asBoolean())))
                throw new IllegalStateException("Snapshot name is owned by another resource");
            SnapshotEnvelope previous = current == null ? null : decode(current);
            if (previous != null && previous.checksum().equals(checksum)) return previous;
            var envelope = new SnapshotEnvelope(1, uid, previous == null ? 1 : Math.addExact(previous.revision(), 1), checksum, Instant.now(), configuration);
            String payload = json.writeValueAsString(envelope);
            if (payload.getBytes(StandardCharsets.UTF_8).length > 512 * 1024) throw new IllegalArgumentException("Snapshot exceeds 512 KiB");
            ObjectNode value = json.createObjectNode().put("apiVersion", "v1").put("kind", "ConfigMap");
            var metadata = value.putObject("metadata").put("name", name(uid)).put("namespace", ns);
            metadata.putObject("labels").put(Resources.OWNER, uid);
            metadata.putArray("ownerReferences").addObject().put("apiVersion", Resources.API).put("kind", "Gateway")
                    .put("name", Resources.name(gateway)).put("uid", uid).put("controller", true).put("blockOwnerDeletion", true);
            value.putObject("data").put("snapshot.json", payload);
            if (current != null) metadata.put("resourceVersion", current.at("/metadata/resourceVersion").asText());
            try { if (current == null) resources.create(value); else resources.replace(value); return envelope; }
            catch (io.fabric8.kubernetes.client.KubernetesClientException conflict) { if (conflict.getCode() != 409) throw conflict; }
        }
        throw new IllegalStateException("Snapshot publication conflicted repeatedly");
    }
    public SnapshotEnvelope decode(JsonNode configMap) { return json.readValue(configMap.at("/data/snapshot.json").asText(), SnapshotEnvelope.class); }
}
