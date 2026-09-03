package com.gihansa.gateway.reliability;

import java.time.Duration;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import com.gihansa.gateway.model.TargetDefinition;
import io.github.resilience4j.circuitbreaker.CircuitBreaker;
import io.github.resilience4j.circuitbreaker.CircuitBreakerConfig;
import org.springframework.stereotype.Component;

@Component
public final class TargetCircuitBreakers {
    private final Map<String, CircuitBreaker> breakers = new ConcurrentHashMap<>();
    private final CircuitBreakerConfig configuration = CircuitBreakerConfig.custom()
            .failureRateThreshold(50).minimumNumberOfCalls(10).slidingWindowSize(20)
            .waitDurationInOpenState(Duration.ofSeconds(20)).permittedNumberOfCallsInHalfOpenState(3).build();

    public CircuitBreaker forTarget(TargetDefinition target) {
        return breakers.computeIfAbsent(target.id(), id -> CircuitBreaker.of("target-" + id, configuration));
    }
}
