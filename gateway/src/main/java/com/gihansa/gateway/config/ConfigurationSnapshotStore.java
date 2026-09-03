package com.gihansa.gateway.config;

import java.util.Objects;
import java.util.concurrent.atomic.AtomicReference;
import java.util.concurrent.atomic.AtomicLong;
import java.time.Instant;

import com.gihansa.gateway.model.GatewayConfigurationSnapshot;
import com.gihansa.gateway.proxy.UpstreamClientRegistry;

public final class ConfigurationSnapshotStore {
    private final AtomicReference<GatewayConfigurationSnapshot> current;
    private final UpstreamClientRegistry clients;
    private final AtomicLong version = new AtomicLong(0);
    private final AtomicReference<Instant> updatedAt = new AtomicReference<>(Instant.now());
    private volatile boolean controlPlaneSnapshot;

    public ConfigurationSnapshotStore(GatewayConfigurationSnapshot initial, UpstreamClientRegistry clients) {
        this.current = new AtomicReference<>(Objects.requireNonNull(initial, "initial"));
        this.clients = Objects.requireNonNull(clients, "clients");
        clients.reconcile(initial);
    }

    public GatewayConfigurationSnapshot current() {
        return current.get();
    }

    public void install(GatewayConfigurationSnapshot snapshot) {
        install(version.incrementAndGet(), snapshot, false);
    }

    public synchronized boolean install(long candidateVersion, GatewayConfigurationSnapshot snapshot,
                                        boolean fromControlPlane) {
        if (candidateVersion <= version.get()) return false;
        GatewayConfigurationSnapshot candidate = Objects.requireNonNull(snapshot, "snapshot");
        current.set(candidate);
        version.set(candidateVersion);
        updatedAt.set(Instant.now());
        controlPlaneSnapshot = fromControlPlane;
        clients.reconcile(candidate);
        return true;
    }

    public long version() { return version.get(); }
    public Instant updatedAt() { return updatedAt.get(); }
    public boolean hasControlPlaneSnapshot() { return controlPlaneSnapshot; }
}
