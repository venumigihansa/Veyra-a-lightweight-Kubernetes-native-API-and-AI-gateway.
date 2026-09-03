package com.gihansa.gateway.websocket;

import com.gihansa.gateway.model.ClientIdentity;
import com.gihansa.gateway.model.ResolvedRoute;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;

@Component
@ConditionalOnProperty(name = "gateway.security.enabled", havingValue = "false", matchIfMissing = true)
public final class NoOpWebSocketLeaseManager implements WebSocketLeaseManager {
    public Mono<ConnectionLease> acquire(ResolvedRoute route, ClientIdentity identity) { return Mono.empty(); }
    public Mono<Void> heartbeat(ConnectionLease lease) { return Mono.empty(); }
    public Mono<Void> release(ConnectionLease lease) { return Mono.empty(); }
}
