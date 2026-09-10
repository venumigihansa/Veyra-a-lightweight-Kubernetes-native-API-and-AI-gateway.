package com.gihansa.gateway.routing;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.Set;

import com.gihansa.gateway.error.GatewayExceptions;
import com.gihansa.gateway.model.RouteMatch;
import com.gihansa.gateway.model.TargetDefinition;
import com.gihansa.gateway.reliability.TargetHealthRegistry;

public final class WeightedRoundRobinTargetSelector implements TargetSelector {
    private final Map<String, State> states = new ConcurrentHashMap<>();
    private final TargetHealthRegistry health;

    public WeightedRoundRobinTargetSelector() { this(new TargetHealthRegistry()); }
    public WeightedRoundRobinTargetSelector(TargetHealthRegistry health) { this.health = health; }

    @Override
    public TargetDefinition select(RouteMatch route) {
        return select(route, Set.of());
    }

    @Override
    public TargetDefinition select(RouteMatch route, Set<String> excludedTargetIds) {
        List<TargetDefinition> eligible = route.snapshot().targetsByUpstreamId()
                .getOrDefault(route.upstream().id(), List.of()).stream()
                .filter(TargetDefinition::enabled)
                .filter(target -> route.route().apiRule() != null || health.isEligible(target.id()))
                .filter(target -> !excludedTargetIds.contains(target.id()))
                .toList();
        if (eligible.isEmpty()) {
            throw GatewayExceptions.upstreamUnavailable();
        }
        return states.computeIfAbsent(route.upstream().id(), ignored -> new State()).select(eligible);
    }

    private static final class State {
        private List<TargetDefinition> targets = List.of();
        private final Map<String, Integer> currentWeights = new HashMap<>();

        synchronized TargetDefinition select(List<TargetDefinition> eligible) {
            if (!targets.equals(eligible)) {
                targets = List.copyOf(eligible);
                currentWeights.clear();
            }
            int total = 0;
            TargetDefinition selected = null;
            int selectedWeight = Integer.MIN_VALUE;
            for (TargetDefinition target : targets) {
                total = Math.addExact(total, target.weight());
                int current = Math.addExact(currentWeights.getOrDefault(target.id(), 0), target.weight());
                currentWeights.put(target.id(), current);
                if (selected == null || current > selectedWeight) {
                    selected = target;
                    selectedWeight = current;
                }
            }
            currentWeights.put(selected.id(), Math.subtractExact(selectedWeight, total));
            return selected;
        }
    }
}
