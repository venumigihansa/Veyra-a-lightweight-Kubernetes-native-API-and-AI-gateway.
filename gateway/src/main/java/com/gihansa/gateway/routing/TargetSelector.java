package com.gihansa.gateway.routing;

import com.gihansa.gateway.model.RouteMatch;
import com.gihansa.gateway.model.TargetDefinition;

public interface TargetSelector {
    TargetDefinition select(RouteMatch route);
}
