package com.gihansa.gateway.ratelimit;

import com.gihansa.gateway.model.RateLimitDecision;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;

@Component
@ConditionalOnProperty(name = "gateway.security.enabled", havingValue = "false", matchIfMissing = true)
public final class NoOpRateLimiter implements RateLimiter {
    @Override
    public Mono<RateLimitDecision> evaluate(RateLimitRequest request) {
        return Mono.just(RateLimitDecision.unlimited());
    }
}
