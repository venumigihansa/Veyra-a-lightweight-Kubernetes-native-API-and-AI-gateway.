package com.gihansa.gateway.websocket;

import com.gihansa.gateway.model.ClientIdentity;
import com.gihansa.gateway.model.WebSocketLimitPolicy;
import reactor.core.publisher.Mono;

public interface WebSocketLeaseManager {
    String LEASES_ATTRIBUTE = WebSocketLeaseManager.class.getName() + ".leases";

    Mono<ConnectionLease> acquire(String policyKey, WebSocketLimitPolicy policy, ClientIdentity identity);
    Mono<Void> heartbeat(ConnectionLease lease);
    Mono<Void> release(ConnectionLease lease);
}
