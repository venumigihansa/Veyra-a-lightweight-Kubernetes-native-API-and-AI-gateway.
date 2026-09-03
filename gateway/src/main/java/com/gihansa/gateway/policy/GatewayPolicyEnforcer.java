package com.gihansa.gateway.policy;

import com.gihansa.gateway.model.ClientIdentity;
import com.gihansa.gateway.model.ResolvedRoute;
import org.springframework.web.server.ServerWebExchange;
import reactor.core.publisher.Mono;

public interface GatewayPolicyEnforcer {
    String IDENTITY_ATTRIBUTE = GatewayPolicyEnforcer.class.getName() + ".identity";

    Mono<ClientIdentity> enforce(ServerWebExchange exchange, ResolvedRoute route);
}
