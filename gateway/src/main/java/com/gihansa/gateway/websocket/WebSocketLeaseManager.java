package com.gihansa.gateway.websocket;

import com.gihansa.gateway.model.ClientIdentity;
import com.gihansa.gateway.model.ResolvedRoute;
import reactor.core.publisher.Mono;

public interface WebSocketLeaseManager {
    String LEASE_ATTRIBUTE = WebSocketLeaseManager.class.getName() + ".lease";

    Mono<ConnectionLease> acquire(ResolvedRoute route, ClientIdentity identity);
    Mono<Void> heartbeat(ConnectionLease lease);
    Mono<Void> release(ConnectionLease lease);
}
