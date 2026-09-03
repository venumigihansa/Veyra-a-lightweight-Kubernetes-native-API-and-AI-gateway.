package com.gihansa.gateway.ratelimit;

import com.gihansa.gateway.model.RateLimitDecision;
import reactor.core.publisher.Mono;

public interface RateLimiter {
    Mono<RateLimitDecision> evaluate(RateLimitRequest request);

    default Mono<Void> refund(RateLimitRequest request) { return Mono.empty(); }
}
