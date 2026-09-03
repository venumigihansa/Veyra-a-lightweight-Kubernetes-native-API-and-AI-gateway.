package com.gihansa.gateway.policy;

import com.gihansa.gateway.model.ClientIdentity;
import com.gihansa.gateway.model.RouteMatch;
import org.springframework.web.server.ServerWebExchange;

public record PolicyContext(
        ServerWebExchange exchange,
        RouteMatch routeMatch,
        ClientIdentity identity) {

    public static PolicyContext create(ServerWebExchange exchange, RouteMatch routeMatch) {
        return new PolicyContext(exchange, routeMatch, null);
    }

    public PolicyContext withIdentity(ClientIdentity value) {
        return new PolicyContext(exchange, routeMatch, value);
    }
}
