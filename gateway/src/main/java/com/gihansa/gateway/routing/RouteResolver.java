package com.gihansa.gateway.routing;

import java.util.Optional;

import com.gihansa.gateway.model.GatewayRequestContext;
import com.gihansa.gateway.model.ResolvedRoute;

public interface RouteResolver {
    Optional<ResolvedRoute> resolve(GatewayRequestContext request);
}
