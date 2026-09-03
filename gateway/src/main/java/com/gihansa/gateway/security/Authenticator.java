package com.gihansa.gateway.security;

import com.gihansa.gateway.model.AuthenticationPolicy;
import com.gihansa.gateway.model.ClientIdentity;
import org.springframework.web.server.ServerWebExchange;
import reactor.core.publisher.Mono;

public interface Authenticator {
    Mono<ClientIdentity> authenticate(ServerWebExchange exchange, AuthenticationPolicy policy);
}
