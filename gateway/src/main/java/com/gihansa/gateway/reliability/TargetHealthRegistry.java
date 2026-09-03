package com.gihansa.gateway.reliability;

import java.time.Instant;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;

import org.springframework.stereotype.Component;

@Component
public final class TargetHealthRegistry {
    private static final int FAILURE_THRESHOLD = 3;
    private final Map<String, State> states = new ConcurrentHashMap<>();

    public boolean isEligible(String targetId) {
        State state = states.get(targetId);
        return state == null || state.healthy;
    }

    public void success(String targetId) {
        State state = states.computeIfAbsent(targetId, ignored -> new State());
        state.failures.set(0); state.healthy = true; state.checkedAt = Instant.now();
    }

    public void failure(String targetId) {
        State state = states.computeIfAbsent(targetId, ignored -> new State());
        if (state.failures.incrementAndGet() >= FAILURE_THRESHOLD) state.healthy = false;
        state.checkedAt = Instant.now();
    }

    public Map<String, TargetHealth> snapshot() {
        return states.entrySet().stream().collect(java.util.stream.Collectors.toUnmodifiableMap(
                Map.Entry::getKey, entry -> new TargetHealth(entry.getValue().healthy,
                        entry.getValue().failures.get(), entry.getValue().checkedAt)));
    }

    public record TargetHealth(boolean healthy, int consecutiveFailures, Instant checkedAt) {}
    private static final class State {
        final AtomicInteger failures = new AtomicInteger();
        volatile boolean healthy = true;
        volatile Instant checkedAt = Instant.EPOCH;
    }
}
