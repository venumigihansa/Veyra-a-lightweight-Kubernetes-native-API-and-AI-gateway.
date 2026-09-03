package com.gihansa.gateway.security;

import com.gihansa.gateway.model.AuthenticationPolicy;
import com.gihansa.gateway.model.ClientIdentity;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ServerWebExchange;
import reactor.core.publisher.Mono;

@Component
@ConditionalOnProperty(name = "gateway.security.enabled", havingValue = "false", matchIfMissing = true)
public final class NoOpAuthenticator implements Authenticator {
    @Override
    public Mono<ClientIdentity> authenticate(ServerWebExchange exchange, AuthenticationPolicy policy) {
        return Mono.just(ClientIdentity.anonymous());
    }
}
