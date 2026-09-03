package com.gihansa.gateway.routing;

import java.util.Optional;

import com.gihansa.gateway.model.GatewayRequestContext;
import com.gihansa.gateway.model.GatewayConfigurationSnapshot;
import com.gihansa.gateway.model.ListenerDefinition;
import com.gihansa.gateway.model.RouteMatch;

public interface RouteResolver {
    Optional<RouteMatch> resolve(GatewayRequestContext request, ListenerDefinition listener,
                                 GatewayConfigurationSnapshot snapshot);
}
