package com.gihansa.gateway.proxy;

import com.gihansa.gateway.model.GatewayProtocol;
import com.gihansa.gateway.model.ResolvedRoute;
import org.springframework.web.server.ServerWebExchange;

import reactor.core.publisher.Mono;

public interface ProxyClient {
    GatewayProtocol protocol();

    Mono<Void> proxy(ServerWebExchange exchange, ResolvedRoute route);
}
