package com.gihansa.gateway.routing;

import java.util.Optional;

import com.gihansa.gateway.model.GatewayConfigurationSnapshot;
import com.gihansa.gateway.model.GatewayRequestContext;
import com.gihansa.gateway.model.ListenerDefinition;

public interface ListenerResolver {
    Optional<ListenerDefinition> resolve(GatewayRequestContext request, GatewayConfigurationSnapshot snapshot);
}
