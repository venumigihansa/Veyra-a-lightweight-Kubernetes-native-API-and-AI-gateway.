package com.gihansa.gateway.config;

import java.util.Objects;
import java.util.concurrent.atomic.AtomicReference;

import com.gihansa.gateway.model.GatewayConfigurationSnapshot;
import com.gihansa.gateway.proxy.UpstreamClientRegistry;

public final class ConfigurationSnapshotStore {
    private final AtomicReference<GatewayConfigurationSnapshot> current;
    private final UpstreamClientRegistry clients;

    public ConfigurationSnapshotStore(GatewayConfigurationSnapshot initial, UpstreamClientRegistry clients) {
        this.current = new AtomicReference<>(Objects.requireNonNull(initial, "initial"));
        this.clients = Objects.requireNonNull(clients, "clients");
        clients.reconcile(initial);
    }

    public GatewayConfigurationSnapshot current() {
        return current.get();
    }

    public void install(GatewayConfigurationSnapshot snapshot) {
        GatewayConfigurationSnapshot candidate = Objects.requireNonNull(snapshot, "snapshot");
        current.set(candidate);
        clients.reconcile(candidate);
    }
}
