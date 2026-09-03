package com.gihansa.gateway.model;

import java.util.Set;

public record ListenerDefinition(
        String id,
        String bindAddress,
        int port,
        Set<GatewayProtocol> protocols,
        Set<String> hostnames,
        TlsMode tlsMode,
        SecretReference certificateReference) {

    public ListenerDefinition {
        protocols = protocols == null ? Set.of() : Set.copyOf(protocols);
        hostnames = hostnames == null ? Set.of() : Set.copyOf(hostnames);
        tlsMode = tlsMode == null ? TlsMode.DISABLED : tlsMode;
    }
}
