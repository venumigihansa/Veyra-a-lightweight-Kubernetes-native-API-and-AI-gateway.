package com.gihansa.gateway.routing;

import com.gihansa.gateway.model.RouteMatch;
import com.gihansa.gateway.model.TargetDefinition;
import java.util.Set;

public interface TargetSelector {
    TargetDefinition select(RouteMatch route);

    default TargetDefinition select(RouteMatch route, Set<String> excludedTargetIds) {
        return select(route);
    }
}
