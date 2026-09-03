package com.gihansa.gateway.routing;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

import com.gihansa.gateway.error.GatewayExceptions;
import com.gihansa.gateway.model.RouteMatch;
import com.gihansa.gateway.model.TargetDefinition;

public final class WeightedRoundRobinTargetSelector implements TargetSelector {
    private final Map<String, State> states = new ConcurrentHashMap<>();

    @Override
    public TargetDefinition select(RouteMatch route) {
        List<TargetDefinition> eligible = route.snapshot().targetsByUpstreamId()
                .getOrDefault(route.upstream().id(), List.of()).stream()
                .filter(TargetDefinition::enabled)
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
