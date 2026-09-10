package com.gihansa.gateway.config;

import java.util.Objects;
import java.util.concurrent.atomic.AtomicReference;
import java.util.concurrent.atomic.AtomicLong;
import java.time.Instant;

import com.gihansa.gateway.model.GatewayConfigurationSnapshot;
import com.gihansa.gateway.proxy.UpstreamClientRegistry;

public final class ConfigurationSnapshotStore {
    public record State(GatewayConfigurationSnapshot snapshot, long version, Instant updatedAt, boolean downloaded,
                        com.gihansa.gateway.kubernetes.GatewayApiConfiguration listeners) {}
    private final AtomicReference<State> current;
    private final UpstreamClientRegistry clients;

    public ConfigurationSnapshotStore(GatewayConfigurationSnapshot initial, UpstreamClientRegistry clients) {
        this.current = new AtomicReference<>(new State(Objects.requireNonNull(initial, "initial"), 0, Instant.now(), false, null));
        this.clients = Objects.requireNonNull(clients, "clients");
        clients.reconcile(initial);
    }

    public GatewayConfigurationSnapshot current() {
        return current.get().snapshot();
    }

    public synchronized void install(GatewayConfigurationSnapshot snapshot) {
        install(current.get().version() + 1, snapshot, false);
    }

    public synchronized boolean install(long candidateVersion, GatewayConfigurationSnapshot snapshot,
                                        boolean fromControlPlane) {
        return install(candidateVersion, snapshot, fromControlPlane, null);
    }
    public synchronized boolean install(long candidateVersion, GatewayConfigurationSnapshot snapshot,
                                        boolean fromControlPlane, com.gihansa.gateway.kubernetes.GatewayApiConfiguration listeners) {
        if (candidateVersion <= current.get().version()) return false;
        GatewayConfigurationSnapshot candidate = Objects.requireNonNull(snapshot, "snapshot");
        clients.reconcile(candidate);
        current.set(new State(candidate, candidateVersion, Instant.now(), fromControlPlane, listeners));
        return true;
    }

    public State state() { return current.get(); }
    public long version() { return current.get().version(); }
    public Instant updatedAt() { return current.get().updatedAt(); }
    public boolean hasControlPlaneSnapshot() { return current.get().downloaded(); }
}
