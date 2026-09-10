package com.gihansa.gateway.reliability;

import com.gihansa.gateway.config.ConfigurationSnapshotStore;
import com.gihansa.gateway.config.GatewayControlPlaneProperties;
import org.springframework.boot.health.contributor.Health;
import org.springframework.boot.health.contributor.ReactiveHealthIndicator;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;

@Component("gatewayReadiness")
public final class GatewayReadinessHealthIndicator implements ReactiveHealthIndicator {
    private final GatewayDrainManager drain;
    private final ConfigurationSnapshotStore snapshots;
    private final GatewayControlPlaneProperties controlPlane;
    @org.springframework.beans.factory.annotation.Value("${minigateway.kubernetes.enabled:false}")
    private boolean kubernetes;

    public GatewayReadinessHealthIndicator(GatewayDrainManager drain, ConfigurationSnapshotStore snapshots,
                                           GatewayControlPlaneProperties controlPlane) {
        this.drain = drain; this.snapshots = snapshots; this.controlPlane = controlPlane;
    }

    @Override public Mono<Health> health() {
        boolean initialSnapshotMissing = (kubernetes || controlPlane.enabled() && controlPlane.requireInitialSnapshot())
                && !snapshots.hasControlPlaneSnapshot();
        if (!drain.acceptingTraffic() || initialSnapshotMissing)
            return Mono.just(Health.down().withDetail("draining", !drain.acceptingTraffic())
                    .withDetail("snapshotVersion", snapshots.version()).build());
        return Mono.just(Health.up().withDetail("snapshotVersion", snapshots.version())
                .withDetail("snapshotUpdatedAt", snapshots.updatedAt()).build());
    }
}
