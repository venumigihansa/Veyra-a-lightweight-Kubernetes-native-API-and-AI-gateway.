package com.gihansa.gateway.policy;

import com.gihansa.gateway.model.ClientIdentity;
import com.gihansa.gateway.model.ResolvedRoute;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ServerWebExchange;
import reactor.core.publisher.Mono;

@Component
@ConditionalOnProperty(name = "gateway.security.enabled", havingValue = "false", matchIfMissing = true)
public final class NoOpGatewayPolicyEnforcer implements GatewayPolicyEnforcer {
    @Override
    public Mono<ClientIdentity> enforce(ServerWebExchange exchange, ResolvedRoute route) {
        return Mono.just(ClientIdentity.anonymous());
    }
}
