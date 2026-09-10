package com.gihansa.controller;

import com.gihansa.kubernetes.Resources;
import org.springframework.stereotype.Component;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.node.ObjectNode;
import java.time.Instant;

/** Lease updates use resourceVersion CAS; a failed renewal immediately fences this process. */
@Component
public final class ControllerLeadership {
    private static final org.slf4j.Logger log = org.slf4j.LoggerFactory.getLogger(ControllerLeadership.class);
    private final Resources resources;
    private final ControllerProperties properties;
    private final ObjectMapper json;
    public ControllerLeadership(Resources resources, ControllerProperties properties, ObjectMapper json) {
        this.resources = resources; this.properties = properties; this.json = json;
    }
    public synchronized boolean renew() {
        try {
            var lease = resources.get("Lease", properties.namespace(), "minigateway-controller");
            Instant now = Instant.now();
            String timestamp = new java.time.format.DateTimeFormatterBuilder().appendInstant(6).toFormatter().format(now);
            if (lease == null) {
                ObjectNode value = json.createObjectNode().put("apiVersion", "coordination.k8s.io/v1").put("kind", "Lease");
                value.putObject("metadata").put("name", "minigateway-controller").put("namespace", properties.namespace());
                value.putObject("spec").put("holderIdentity", properties.identity()).put("leaseDurationSeconds", 15)
                        .put("acquireTime", timestamp).put("renewTime", timestamp);
                resources.create(value); return true;
            }
            var spec = lease.path("spec");
            boolean ours = properties.identity().equals(spec.path("holderIdentity").asText());
            boolean expired = Instant.parse(spec.path("renewTime").asText(Instant.EPOCH.toString()))
                    .plusSeconds(spec.path("leaseDurationSeconds").asInt(15)).isBefore(now);
            if (!ours && !expired) return false;
            ObjectNode candidate = (ObjectNode) lease.deepCopy();
            ((ObjectNode) candidate.path("spec")).put("holderIdentity", properties.identity()).put("renewTime", timestamp)
                    .put("leaseDurationSeconds", 15);
            resources.replace(candidate); return true;
        } catch (RuntimeException unavailableOrConflict) { log.debug("Lease renewal failed", unavailableOrConflict); return false; }
    }
}
