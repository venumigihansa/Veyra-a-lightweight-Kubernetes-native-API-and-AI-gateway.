package com.gihansa.gateway.observability;

import java.util.concurrent.TimeUnit;
import com.gihansa.gateway.config.ConfigurationSnapshotStore;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.Timer;
import org.springframework.stereotype.Component;

@Component
public final class GatewayMetrics {
    private final MeterRegistry registry;
    public GatewayMetrics(MeterRegistry registry, ConfigurationSnapshotStore snapshots) {
        this.registry = registry;
        registry.gauge("gateway.configuration.version", snapshots, ConfigurationSnapshotStore::version);
    }
    public Timer.Sample start() { return Timer.start(registry); }
    public void complete(Timer.Sample sample, String route, int status) {
        sample.stop(registry.timer("gateway.requests", "route", route, "status", Integer.toString(status)));
    }
    public void targetSelected(String upstream, String target) {
        registry.counter("gateway.target.selections", "upstream", upstream, "target", target).increment();
    }
}
